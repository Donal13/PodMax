package com.donnydon.podmax.data

import android.content.Context
import android.os.SystemClock
import androidx.room.withTransaction
import com.donnydon.podmax.data.db.AutoQueue
import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.db.QueueEntity
import com.donnydon.podmax.data.db.PodDatabase
import com.donnydon.podmax.data.db.FeedError
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.db.isPrivate
import com.donnydon.podmax.data.db.login
import com.donnydon.podmax.data.feed.FeedParseException
import com.donnydon.podmax.data.feed.FeedParser
import com.donnydon.podmax.data.feed.Opml
import com.donnydon.podmax.data.feed.ParsedFeed
import com.donnydon.podmax.data.feed.Recommendations
import com.donnydon.podmax.data.net.FeedLogin
import com.donnydon.podmax.data.net.HostLogin
import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.net.HttpStatusException
import com.donnydon.podmax.data.net.PrivateFeeds
import com.donnydon.podmax.data.search.Countries
import com.donnydon.podmax.data.search.DirectoryPodcast
import com.donnydon.podmax.data.search.FeedFinder
import com.donnydon.podmax.data.search.PodcastDirectory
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
import okhttp3.HttpUrl
import okhttp3.Request
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

class PodcastRepository(
    private val context: Context,
    private val db: PodDatabase,
    private val settings: SettingsRepository,
    private val downloads: Downloads,
    private val directory: PodcastDirectory,
) {
    private val podcastDao = db.podcastDao()
    private val episodeDao = db.episodeDao()
    private val queueDao = db.queueDao()
    private val refreshMutex = Mutex()
    private val freshLinkMutex = Mutex()
    private val freshLinksAt = HashMap<Long, Long>()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    // ---- Feeds -------------------------------------------------------------------------------

    private sealed interface FetchResult {
        data object NotModified : FetchResult
        data class Fetched(val feed: ParsedFeed, val etag: String?, val lastModified: String?) : FetchResult
    }

    private suspend fun fetch(
        url: String,
        login: FeedLogin?,
        etag: String? = null,
        lastModified: String? = null,
        maxItems: Int = Int.MAX_VALUE,
    ): FetchResult = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).apply {
            etag?.let { header("If-None-Match", it) }
            lastModified?.let { header("If-Modified-Since", it) }
            login?.let { tag(HostLogin::class.java, HostLogin.forFeed(url, it)) }
        }.build()
        Http.client.newCall(request).execute().use { response ->
            if (response.code == 304) return@withContext FetchResult.NotModified
            if (!response.isSuccessful) {
                throw HttpStatusException(response.code, "The feed returned HTTP ${response.code}")
            }
            if (FeedFinder.isWebPage(response.peekBody(2048).string())) {
                throw WebPageException(response.request.url, response.peekBody(MAX_PAGE_BYTES).string())
            }
            val feed = try {
                response.body!!.byteStream().use { FeedParser().parse(it, maxItems) }
            } catch (e: XmlPullParserException) {
                throw FeedParseException("This doesn't look like a podcast feed")
            }
            FetchResult.Fetched(feed, response.header("ETag"), response.header("Last-Modified"))
        }
    }

    /** Fetches a whole feed, even if the host says it hasn't changed. */
    private suspend fun fetchAll(url: String, login: FeedLogin?): FetchResult.Fetched =
        fetch(url, login) as? FetchResult.Fetched ?: throw FeedParseException("The feed could not be read")

    /** What an address turned out to be. */
    sealed interface Opened {
        data class Podcast(val id: Long) : Opened

        /** A website with several podcasts to choose from. */
        data class Choice(val podcasts: List<DirectoryPodcast>) : Opened
    }

    /**
     * Opens whatever address the listener has: a feed, a link to Apple Podcasts or the show's
     * website. Podcasts are stored as by [loadFeed].
     */
    suspend fun open(address: String, login: FeedLogin? = null): Opened {
        val url = normalizeFeedUrl(address)
        FeedFinder.appleId(url)?.let { id ->
            val podcast = directory.lookup(listOf(id), FeedFinder.appleCountry(url) ?: country()).firstOrNull()
                ?: throw FeedParseException("Apple doesn't list a public feed for this podcast. It may be for subscribers only.")
            return Opened.Podcast(loadFeed(podcast.feedUrl))
        }
        FeedFinder.withoutFeed(url)?.let { throw FeedParseException(it) }
        val page = try {
            return Opened.Podcast(loadFeed(address, login))
        } catch (e: WebPageException) {
            e
        }
        val found = podcastsOn(page)
        return when (found.size) {
            0 -> throw FeedParseException("There's no podcast feed on that page. Try searching for the show by name.")
            1 -> Opened.Podcast(loadFeed(found.single().feedUrl))
            else -> Opened.Choice(found)
        }
    }

    private suspend fun country() = Countries.resolve(settings.current().directoryCountry)

    /** The podcasts a web page links to; just the one if the page is clearly about it. */
    private suspend fun podcastsOn(page: WebPageException): List<DirectoryPodcast> = coroutineScope {
        val links = FeedFinder.links(page.url, page.html)
        val listed = async {
            runCatching { directory.lookup(links.appleIds, country()) }.getOrDefault(emptyList())
        }
        // Blogs announce feeds too; only those with audio among the first items count.
        val feeds = links.feeds.map { url -> async { runCatching { peek(url, maxItems = 10) }.getOrNull() } }.awaitAll()
        feeds.take(links.ownFeeds).filterNotNull().firstOrNull()?.let { return@coroutineScope listOf(it) }
        // The same show is often linked both ways, sometimes with different addresses.
        (feeds.filterNotNull() + listed.await()).distinctBy { it.feedUrl }.distinctBy { it.title.lowercase() }
    }

    /**
     * Reads the top of a feed without storing anything, to show what it is. Null if none of the
     * first [maxItems] items has audio.
     */
    suspend fun peek(feedUrl: String, maxItems: Int): DirectoryPodcast? {
        val feed = (fetch(feedUrl, login = null, maxItems = maxItems) as? FetchResult.Fetched)?.feed ?: return null
        if (feed.episodes.isEmpty()) return null
        return DirectoryPodcast(feed.title, feed.author, feedUrl, feed.artworkUrl, genre = null)
    }

    /**
     * Fetches a feed and stores it. A feed not in the database yet is stored as an unsubscribed
     * preview. The login may also be part of the address (https://user:password@host/feed).
     * Returns the podcast id.
     */
    suspend fun loadFeed(feedUrl: String, login: FeedLogin? = null): Long {
        val (url, embedded) = FeedLogin.split(normalizeFeedUrl(feedUrl))
        val newLogin = login ?: embedded
        val existing = podcastDao.getByFeedUrl(url)
        if (existing != null) {
            if (newLogin != null && newLogin != existing.login) {
                store(existing.id, url, fetchAll(url, newLogin), existing.subscribed, FeedLink(url, newLogin))
            } else {
                runCatching { refreshPodcast(existing, markNew = existing.subscribed) }
            }
            return existing.id
        }
        return store(null, url, fetchAll(url, newLogin), markNew = false, FeedLink(url, newLogin)).first
    }

    /**
     * Points a podcast at a new address or login, keeping its episodes, positions and downloads.
     * Nothing changes unless the new address works and belongs to the same podcast.
     */
    suspend fun changeFeedLink(podcastId: Long, feedUrl: String, login: FeedLogin?) {
        val podcast = podcastDao.get(podcastId) ?: return
        val (url, embedded) = FeedLogin.split(normalizeFeedUrl(feedUrl))
        val link = FeedLink(url, login ?: embedded)
        val other = podcastDao.getByFeedUrl(url)?.takeIf { it.id != podcastId }
        if (other?.subscribed == true) throw FeedParseException("You already follow a podcast with that link")
        val result = fetchAll(url, link.login)
        val known = episodeDao.allForPodcast(podcastId)
        if (!isSamePodcast(podcast.title, known, result.feed)) {
            throw FeedParseException("That link is for a different podcast: ${result.feed.title}")
        }
        if (other != null) {
            // The listener looked at the new link first; that preview makes way for the real thing.
            unsubscribe(other.id)
            if (podcastDao.get(other.id) != null) {
                throw FeedParseException("An episode from that link is in the player. Play something else, then try again.")
            }
        }
        store(podcastId, url, result, markNew = false, link)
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
            db.folderDao().removePodcast(podcastId)
        } else {
            podcastDao.delete(podcastId)
        }
        WidgetUpdater.updateQueue(context)
    }

    suspend fun updatePodcast(podcast: PodcastEntity) = podcastDao.update(podcast)

    /** Refreshes one podcast and auto-downloads what's new, if enabled. Returns the new episodes. */
    suspend fun refreshPodcast(podcast: PodcastEntity, markNew: Boolean = true): List<EpisodeEntity> =
        refresh(podcast, markNew, podcast.etag, podcast.lastModified)

    private suspend fun refresh(
        podcast: PodcastEntity,
        markNew: Boolean,
        etag: String?,
        lastModified: String?,
    ): List<EpisodeEntity> {
        val result = try {
            fetch(podcast.feedUrl, podcast.login, etag, lastModified)
        } catch (e: HttpStatusException) {
            podcastDao.setFeedError(podcast.id, e.code, System.currentTimeMillis())
            throw e
        } catch (e: FeedParseException) {
            podcastDao.setFeedError(podcast.id, FeedError.UNREADABLE, System.currentTimeMillis())
            throw e
        }
        if (result is FetchResult.NotModified) {
            podcastDao.setRefreshed(podcast.id, System.currentTimeMillis())
            return emptyList()
        }
        val new = store(podcast.id, podcast.feedUrl, result as FetchResult.Fetched, markNew).second
        // Here rather than in refreshAll: an episode is only new to the refresh that finds it.
        if (new.isEmpty()) return new
        // Read again: the listener may have turned these off during the fetch.
        val current = podcastDao.get(podcast.id)?.takeIf { it.subscribed } ?: return new
        if (current.autoDownload) downloads.enqueueNew(current, new)
        if (current.autoQueue != AutoQueue.OFF) queueNew(new, atTop = current.autoQueue == AutoQueue.AT_TOP)
        return new
    }

    /**
     * The current audio address of an episode whose [failedUrl] was refused, or null if the feed
     * has nothing newer. Asks each feed at most once a minute, however many episodes fail.
     */
    suspend fun freshAudioUrl(episodeId: Long, failedUrl: String): String? = freshLinkMutex.withLock {
        val episode = episodeDao.get(episodeId) ?: return@withLock null
        if (episode.audioUrl != failedUrl) return@withLock episode.audioUrl
        val podcast = podcastDao.get(episode.podcastId) ?: return@withLock null
        val now = SystemClock.elapsedRealtime()
        if (now - (freshLinksAt[podcast.id] ?: -FRESH_LINK_INTERVAL_MS) < FRESH_LINK_INTERVAL_MS) return@withLock null
        freshLinksAt[podcast.id] = now
        // Without an etag: "not modified" would leave us with the expired links.
        runCatching { refresh(podcast, markNew = podcast.subscribed, etag = null, lastModified = null) }
        episodeDao.get(episodeId)?.audioUrl?.takeIf { it != failedUrl }
    }

    /** An address chosen by the listener, as opposed to one the feed announces. */
    private class FeedLink(val url: String, val login: FeedLogin?)

    private suspend fun store(
        existingId: Long?,
        url: String,
        result: FetchResult.Fetched,
        markNew: Boolean,
        link: FeedLink? = null,
    ): Pair<Long, List<EpisodeEntity>> = db.withTransaction {
        // Read again: settings may have changed, or the podcast been unfollowed, during the fetch.
        val existing = existingId?.let {
            podcastDao.get(it)?.takeIf { p -> link != null || p.feedUrl == url }
                ?: return@withTransaction it to emptyList()
        }
        val feed = result.feed
        val now = System.currentTimeMillis()
        val latest = feed.episodes.maxOfOrNull { it.pubDate } ?: 0L
        val private = existing?.isPrivate == true || link?.login != null || feed.unlisted || PrivateFeeds.looksPrivate(url)
        val newUrl = feed.newFeedUrl?.takeIf { it.startsWith("http") && it != url }
            // A private feed must not be swapped for the show's public one.
            ?.takeIf { !private || PrivateFeeds.looksPrivate(it) }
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
                    privateFeed = true.takeIf { feed.unlisted },
                    recommendations = Recommendations.encode(feed.recommendations),
                    username = link?.login?.username,
                    password = link?.login?.password,
                )
            )
        } else {
            podcastDao.update(
                existing.copy(
                    feedUrl = newUrl ?: url,
                    title = feed.title,
                    author = feed.author,
                    description = feed.description,
                    artworkUrl = feed.artworkUrl ?: existing.artworkUrl,
                    link = feed.link,
                    lastRefreshAt = now,
                    latestEpisodeAt = maxOf(latest, existing.latestEpisodeAt),
                    etag = if (newUrl != null) null else result.etag,
                    lastModified = if (newUrl != null) null else result.lastModified,
                    privateFeed = existing.privateFeed ?: true.takeIf { feed.unlisted },
                    recommendations = Recommendations.encode(feed.recommendations),
                    username = if (link != null) link.login?.username else existing.username,
                    password = if (link != null) link.login?.password else existing.password,
                    feedErrorCode = FeedError.NONE,
                    feedErrorSince = 0,
                )
            )
            existing.id
        }
        val known = KnownEpisodes(
            episodeDao.allForPodcast(podcastId), feed.episodes, matchTitles = existing != null && link != null,
        )
        // A podcast from a backup whose feed is read for the first time: only what was published
        // since the backup is news, the rest is its back catalogue.
        val newSince = if (existing != null && existing.lastRefreshAt == 0L) existing.latestEpisodeAt else null
        val toInsert = ArrayList<EpisodeEntity>()
        val toUpdate = ArrayList<EpisodeEntity>()
        for (e in feed.episodes) {
            val old = known.find(e)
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
                    isNew = markNew && (newSince == null || e.pubDate > newSince),
                    addedAt = now,
                )
            } else {
                val updated = old.copy(
                    guid = known.guidFor(e, old),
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
        podcastId to if (newSince == null) inserted else inserted.filter { it.isNew }
    }

    /**
     * Refreshes every subscription. New episodes are announced in a notification when [notify] is
     * set. Returns the number of new episodes.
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
                            p to runCatching { refreshPodcast(p, markNew = true) }
                        }
                    }
                }.awaitAll()
            }
            // A host that can't be reached is only worth noting when the phone is clearly online.
            if (results.any { it.second.isSuccess }) {
                for ((podcast, result) in results) {
                    val e = result.exceptionOrNull()
                    if (e is IOException && e !is HttpStatusException) {
                        podcastDao.setFeedError(podcast.id, FeedError.UNREACHABLE, System.currentTimeMillis())
                    }
                }
            }
            val s = settings.current()
            val fresh = results.map { (p, r) -> p to r.getOrDefault(emptyList()) }.filter { it.second.isNotEmpty() }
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
            if (settings.current().autoDeletePlayed) {
                val starred = ids.chunked(500).flatMap { episodeDao.starredAmong(it) }.toSet()
                downloads.delete(ids - starred)
            }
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

    private suspend fun editQueue(change: (List<QueueEntity>) -> List<QueueEntity>) {
        queueDao.edit(change)
        WidgetUpdater.updateQueue(context)
    }

    suspend fun addToQueueEnd(episodeId: Long) =
        editQueue { queue -> queue.filter { it.episodeId != episodeId } + QueueEntity(episodeId) }

    suspend fun addToQueueNext(episodeId: Long) =
        editQueue { queue -> listOf(QueueEntity(episodeId)) + queue.filter { it.episodeId != episodeId } }

    /** Adds what a feed just published, oldest first so a series plays in order. */
    private suspend fun queueNew(episodes: List<EpisodeEntity>, atTop: Boolean) {
        // A feed that moved can present its whole archive as new; don't bury Up Next under it.
        val new = episodes.sortedByDescending { it.pubDate }.take(MAX_AUTO_QUEUED).reversed()
            .map { QueueEntity(it.id, automatic = true) }
        editQueue { queue -> if (atTop) new + queue else queue + new }
    }

    suspend fun removeFromQueue(episodeId: Long) {
        queueDao.remove(episodeId)
        WidgetUpdater.updateQueue(context)
    }

    suspend fun reorderQueue(order: List<Long>) = editQueue { queue ->
        val entries = queue.associateBy { it.episodeId }
        // Episodes that were added while the listener was dragging stay, at the end.
        order.map { entries[it] ?: QueueEntity(it) } + queue.filter { it.episodeId !in order }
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

    suspend fun hasPrivateFeeds(): Boolean = podcastDao.subscriptions().any { it.isPrivate }

    suspend fun exportOpml(output: OutputStream, includePrivate: Boolean) {
        val podcasts = podcastDao.subscriptions().filter { includePrivate || !it.isPrivate }
        withContext(Dispatchers.IO) { Opml.write(podcasts, output) }
    }

    suspend fun cleanUpPreviews() {
        podcastDao.deleteStalePreviews(settings.current().lastEpisodeId)
    }

    companion object {
        private const val FRESH_LINK_INTERVAL_MS = 60_000L
        private const val MAX_AUTO_QUEUED = 10
        private const val MAX_PAGE_BYTES = 3L * 1024 * 1024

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

/** The address leads to a web page, not a feed. */
class WebPageException(val url: HttpUrl, val html: String) : FeedParseException("That's a web page, not a podcast feed")

/**
 * The length to keep when a feed refresh brings [feedDurationMs] for a known episode. Hosts that
 * insert ads serve audio longer than the feed claims, so once an episode has been started the length
 * the player measured wins. Otherwise "time left" jumps, and a position near the end looks finished.
 */
internal fun refreshedDuration(old: EpisodeEntity, feedDurationMs: Long): Long {
    val started = old.positionMs > 0 || old.lastPlayedAt > 0
    return if (old.durationMs > 0 && (started || feedDurationMs <= 0)) old.durationMs else feedDurationMs.coerceAtLeast(0)
}
