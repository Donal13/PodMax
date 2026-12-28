package com.donnydon.podmax.data

import android.content.Context
import androidx.room.withTransaction
import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.db.PodDatabase
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.feed.FeedParseException
import com.donnydon.podmax.data.feed.FeedParser
import com.donnydon.podmax.data.feed.Opml
import com.donnydon.podmax.data.feed.ParsedFeed
import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.settings.SettingsRepository
import com.donnydon.podmax.download.Downloads
import com.donnydon.podmax.work.Notifications
import com.donnydon.podmax.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class PodcastRepository(
    private val context: Context,
    private val db: PodDatabase,
    private val settings: SettingsRepository,
    private val downloads: Downloads,
) {
    private val podcastDao = db.podcastDao()
    private val episodeDao = db.episodeDao()
    private val queueDao = db.queueDao()
    private val refreshMutex = Mutex()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    // ---- Feeds -------------------------------------------------------------------------------

    private sealed interface FetchResult {
        data object NotModified : FetchResult
        data class Fetched(val feed: ParsedFeed, val etag: String?, val lastModified: String?) : FetchResult
    }

    private suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url).apply {
                etag?.let { header("If-None-Match", it) }
                lastModified?.let { header("If-Modified-Since", it) }
            }.build()
            Http.client.newCall(request).execute().use { response ->
                if (response.code == 304) return@withContext FetchResult.NotModified
                if (!response.isSuccessful) throw IOException("The feed returned HTTP ${response.code}")
                val feed = response.body!!.byteStream().use { FeedParser().parse(it) }
                FetchResult.Fetched(feed, response.header("ETag"), response.header("Last-Modified"))
            }
        }

    /**
     * Fetches a feed and stores it. A feed not in the database yet is stored as an unsubscribed
     * preview. Returns the podcast id.
     */
    suspend fun loadFeed(feedUrl: String): Long {
        val url = normalizeFeedUrl(feedUrl)
        val existing = podcastDao.getByFeedUrl(url)
        if (existing != null) {
            runCatching { refreshPodcast(existing, markNew = existing.subscribed) }
            return existing.id
        }
        val result = fetch(url, null, null) as? FetchResult.Fetched
            ?: throw FeedParseException("The feed could not be read")
        return store(null, url, result, markNew = false).first
    }

    suspend fun subscribe(podcastId: Long) {
        val p = podcastDao.get(podcastId) ?: return
        if (!p.subscribed) {
            podcastDao.update(p.copy(subscribed = true, subscribedAt = System.currentTimeMillis()))
        }
    }

    suspend fun subscribeToUrl(feedUrl: String): Long {
        val id = loadFeed(feedUrl)
        subscribe(id)
        return id
    }

    suspend fun unsubscribe(podcastId: Long) {
        val files = episodeDao.withFilesForPodcast(podcastId)
        files.forEach { downloads.delete(it.id) }
        val keep = settings.current().lastEpisodeId
        val current = episodeDao.get(keep)
        if (current != null && current.podcastId == podcastId) {
            // Keep the row (and the playing episode) but drop it from the library.
            podcastDao.get(podcastId)?.let { podcastDao.update(it.copy(subscribed = false)) }
        } else {
            podcastDao.delete(podcastId)
        }
        WidgetUpdater.updateQueue(context)
    }

    suspend fun updatePodcast(podcast: PodcastEntity) = podcastDao.update(podcast)

    /** Refreshes one podcast; returns the episodes that are new since the last refresh. */
    suspend fun refreshPodcast(podcast: PodcastEntity, markNew: Boolean = true): List<EpisodeEntity> {
        val result = fetch(podcast.feedUrl, podcast.etag, podcast.lastModified)
        if (result is FetchResult.NotModified) {
            podcastDao.update(podcast.copy(lastRefreshAt = System.currentTimeMillis()))
            return emptyList()
        }
        return store(podcast, podcast.feedUrl, result as FetchResult.Fetched, markNew).second
    }

    private suspend fun store(
        existing: PodcastEntity?,
        url: String,
        result: FetchResult.Fetched,
        markNew: Boolean,
    ): Pair<Long, List<EpisodeEntity>> = db.withTransaction {
        val feed = result.feed
        val now = System.currentTimeMillis()
        val latest = feed.episodes.maxOfOrNull { it.pubDate } ?: 0L
        val newUrl = feed.newFeedUrl?.takeIf { it.startsWith("http") && it != url }
            ?.takeIf { podcastDao.getByFeedUrl(it) == null }
        val podcastId = if (existing == null) {
            podcastDao.insert(
                PodcastEntity(
                    feedUrl = newUrl ?: url,
                    title = feed.title,
                    author = feed.author,
                    description = feed.description,
                    artworkUrl = feed.artworkUrl,
                    link = feed.link,
                    lastRefreshAt = now,
                    latestEpisodeAt = latest,
                    etag = result.etag,
                    lastModified = result.lastModified,
                )
            )
        } else {
            podcastDao.update(
                existing.copy(
                    feedUrl = newUrl ?: existing.feedUrl,
                    title = feed.title,
                    author = feed.author,
                    description = feed.description,
                    artworkUrl = feed.artworkUrl ?: existing.artworkUrl,
                    link = feed.link,
                    lastRefreshAt = now,
                    latestEpisodeAt = maxOf(latest, existing.latestEpisodeAt),
                    etag = if (newUrl != null) null else result.etag,
                    lastModified = if (newUrl != null) null else result.lastModified,
                )
            )
            existing.id
        }
        val known = episodeDao.allForPodcast(podcastId).associateBy { it.guid }
        val toInsert = ArrayList<EpisodeEntity>()
        val toUpdate = ArrayList<EpisodeEntity>()
        for (e in feed.episodes) {
            val old = known[e.guid]
            if (old == null) {
                toInsert += EpisodeEntity(
                    podcastId = podcastId,
                    guid = e.guid,
                    title = e.title,
                    description = e.description,
                    audioUrl = e.audioUrl,
                    mimeType = e.mimeType,
                    fileSize = e.fileSize,
                    durationMs = e.durationMs,
                    pubDate = e.pubDate.takeIf { it > 0 } ?: now,
                    imageUrl = e.imageUrl,
                    link = e.link,
                    chaptersUrl = e.chaptersUrl,
                    season = e.season,
                    episodeNumber = e.episodeNumber,
                    episodeType = e.episodeType,
                    isNew = markNew,
                    addedAt = now,
                )
            } else {
                val updated = old.copy(
                    title = e.title,
                    description = e.description,
                    audioUrl = e.audioUrl,
                    mimeType = e.mimeType,
                    fileSize = if (e.fileSize > 0) e.fileSize else old.fileSize,
                    durationMs = refreshedDuration(old, e.durationMs),
                    pubDate = if (e.pubDate > 0) e.pubDate else old.pubDate,
                    imageUrl = e.imageUrl,
                    link = e.link,
                    chaptersUrl = e.chaptersUrl,
                    season = e.season,
                    episodeNumber = e.episodeNumber,
                    episodeType = e.episodeType,
                )
                if (updated != old) toUpdate += updated
            }
        }
        val ids = if (toInsert.isEmpty()) emptyList() else episodeDao.insertAll(toInsert)
        if (toUpdate.isNotEmpty()) episodeDao.updateAll(toUpdate)
        val inserted = toInsert.zip(ids).filter { it.second > 0 }.map { (e, id) -> e.copy(id = id) }
        podcastId to inserted
    }

    /**
     * Refreshes every subscription. New episodes are auto-downloaded where enabled and announced
     * in a notification when [notify] is set. Returns the number of new episodes.
     */
    suspend fun refreshAll(notify: Boolean): Int {
        if (!refreshMutex.tryLock()) {
            // Another refresh is running; wait for it rather than starting a second one.
            refreshMutex.withLock { }
            return 0
        }
        _refreshing.value = true
        try {
            val podcasts = podcastDao.subscriptions()
            val gate = Semaphore(6)
            val results = coroutineScope {
                podcasts.map { p ->
                    async {
                        gate.withPermit {
                            p to runCatching { refreshPodcast(p, markNew = true) }.getOrDefault(emptyList())
                        }
                    }
                }.awaitAll()
            }
            val s = settings.current()
            val fresh = results.filter { it.second.isNotEmpty() }
            for ((podcast, episodes) in fresh) {
                if (podcast.autoDownload) episodes.forEach { downloads.enqueue(it.id) }
            }
            if (notify && s.notifyNewEpisodes) {
                val announce = fresh.filter { it.first.notifyNewEpisodes }
                    .flatMap { (p, eps) -> eps.map { p.title to it.title } }
                if (announce.isNotEmpty()) Notifications.showNewEpisodes(context, announce)
            }
            return fresh.sumOf { it.second.size }
        } finally {
            _refreshing.value = false
            refreshMutex.unlock()
        }
    }

    // ---- Episodes ----------------------------------------------------------------------------

    suspend fun setPlayed(ids: List<Long>, played: Boolean) {
        episodeDao.setPlayed(ids, played)
        if (played) {
            ids.forEach { queueDao.remove(it) }
            if (settings.current().autoDeletePlayed) ids.forEach { downloads.delete(it) }
            WidgetUpdater.updateQueue(context)
        }
    }

    suspend fun markAllPlayed(podcastId: Long) {
        val ids = episodeDao.allForPodcast(podcastId).filter { !it.played }.map { it.id }
        if (ids.isNotEmpty()) setPlayed(ids, true)
    }

    suspend fun clearNew(podcastId: Long) = episodeDao.clearNewForPodcast(podcastId)

    suspend fun setStarred(id: Long, starred: Boolean) = episodeDao.setStarred(id, starred)

    suspend fun clearHistory() = episodeDao.clearHistory()

    // ---- Queue -------------------------------------------------------------------------------

    suspend fun addToQueueEnd(episodeId: Long) {
        val order = queueDao.all().map { it.episodeId }.filter { it != episodeId } + episodeId
        queueDao.replace(order)
        WidgetUpdater.updateQueue(context)
    }

    suspend fun addToQueueNext(episodeId: Long) {
        val order = listOf(episodeId) + queueDao.all().map { it.episodeId }.filter { it != episodeId }
        queueDao.replace(order)
        WidgetUpdater.updateQueue(context)
    }

    suspend fun removeFromQueue(episodeId: Long) {
        queueDao.remove(episodeId)
        WidgetUpdater.updateQueue(context)
    }

    suspend fun reorderQueue(order: List<Long>) {
        queueDao.replace(order)
        WidgetUpdater.updateQueue(context)
    }

    suspend fun clearQueue() {
        queueDao.clear()
        WidgetUpdater.updateQueue(context)
    }

    // ---- OPML --------------------------------------------------------------------------------

    /** Subscribes to every feed in an OPML file. Returns (subscribed, failed). */
    suspend fun importOpml(input: InputStream, onProgress: (done: Int, total: Int) -> Unit): Pair<Int, Int> {
        val entries = withContext(Dispatchers.IO) { Opml.read(input) }
        var done = 0
        var ok = 0
        val gate = Semaphore(4)
        coroutineScope {
            entries.map { entry ->
                async {
                    gate.withPermit {
                        val success = runCatching { subscribeToUrl(entry.feedUrl) }.isSuccess
                        synchronized(this@PodcastRepository) {
                            done++
                            if (success) ok++
                        }
                        onProgress(done, entries.size)
                    }
                }
            }.awaitAll()
        }
        return ok to (entries.size - ok)
    }

    suspend fun exportOpml(output: OutputStream) {
        val podcasts = podcastDao.subscriptions()
        withContext(Dispatchers.IO) { Opml.write(podcasts, output) }
    }

    suspend fun cleanUpPreviews() {
        podcastDao.deleteStalePreviews(settings.current().lastEpisodeId)
    }

    companion object {
        /** Turns podcast-app links (itpc://, pcast://, feed://, podcast://) into a fetchable URL. */
        fun normalizeFeedUrl(raw: String): String {
            var s = raw.trim()
            val schemes = listOf("itpc://", "pcast://", "feed://", "podcast://", "podcasts://", "rss://")
            for (scheme in schemes) {
                if (s.startsWith(scheme, ignoreCase = true)) {
                    s = s.substring(scheme.length)
                    if (s.startsWith("http://", true) || s.startsWith("https://", true)) return s
                    return "https://$s"
                }
            }
            if (s.startsWith("feed:", true)) s = s.substring(5)
            if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "https://$s"
            return s
        }
    }
}

/**
 * The length to keep when a feed refresh brings [feedDurationMs] for a known episode. Hosts that
 * insert ads serve audio longer than the feed claims, so once an episode has been started the length
 * the player measured wins. Otherwise "time left" jumps, and a position near the end looks finished.
 */
internal fun refreshedDuration(old: EpisodeEntity, feedDurationMs: Long): Long {
    val started = old.positionMs > 0 || old.lastPlayedAt > 0
    return if (old.durationMs > 0 && (started || feedDurationMs <= 0)) old.durationMs else feedDurationMs.coerceAtLeast(0)
}
