package com.donnydon.podmax.data.backup

import android.content.Context
import androidx.room.withTransaction
import com.donnydon.podmax.data.PodcastRepository
import com.donnydon.podmax.data.db.DownloadState
import com.donnydon.podmax.data.db.FolderEntity
import com.donnydon.podmax.data.db.PodDatabase
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.db.QueueEntity
import com.donnydon.podmax.data.db.isPrivate
import com.donnydon.podmax.data.settings.SettingsRepository
import com.donnydon.podmax.download.Downloads
import com.donnydon.podmax.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Saves the whole library to a file the listener keeps, and brings it back. Restoring adds to
 * what's on the phone and never removes anything.
 */
class Backups(
    private val context: Context,
    private val db: PodDatabase,
    private val settings: SettingsRepository,
    private val repository: PodcastRepository,
    private val downloads: Downloads,
) {
    private val podcastDao = db.podcastDao()
    private val episodeDao = db.episodeDao()
    private val queueDao = db.queueDao()
    private val folderDao = db.folderDao()
    private val bookmarkDao = db.bookmarkDao()

    private suspend fun podcasts() = podcastDao.toBackUp(settings.current().lastEpisodeId)

    suspend fun hasPrivateFeeds(): Boolean = podcasts().any { it.isPrivate }

    suspend fun create(output: OutputStream, includePrivate: Boolean): BackupSummary = withContext(Dispatchers.IO) {
        // Written and checked here first, so a backup either arrives whole or fails visibly.
        val file = File(context.cacheDir, "backup.tmp")
        try {
            val summary = BackupFile.Writer(file.outputStream(), System.currentTimeMillis()).use { write(it, includePrivate) }
            check(file.inputStream().use { BackupFile.read(it) } == summary)
            output.use { out -> file.inputStream().use { it.copyTo(out) } }
            summary
        } finally {
            file.delete()
        }
    }

    private suspend fun write(writer: BackupFile.Writer, includePrivate: Boolean): BackupSummary {
        val current = settings.current().lastEpisodeId
        val queue = queueDao.all().associateBy { it.episodeId }
        writer.settings(settings.export())
        for (podcast in podcasts()) {
            if (podcast.isPrivate && !includePrivate) continue
            writer.podcast(BackupPodcast(podcast, folderDao.forPodcast(podcast.id)))
            val bookmarks = bookmarkDao.forPodcast(podcast.id).groupBy { it.episodeId }
            for (e in episodeDao.toBackUp(podcast.id, current)) {
                writer.episode(
                    BackupEpisode(
                        e,
                        queuePosition = queue[e.id]?.position,
                        current = e.id == current,
                        downloaded = e.downloadState == DownloadState.DONE,
                        queuedAutomatically = queue[e.id]?.automatic == true,
                        bookmarks = bookmarks[e.id].orEmpty(),
                    )
                )
            }
        }
        return writer.finish()
    }

    /** A backup the listener picked, copied so that it's read whole before anything changes. */
    private val picked get() = File(context.cacheDir, "restore.tmp")

    /** Checks a backup and keeps it ready for [restore]. */
    suspend fun open(input: InputStream): BackupSummary = withContext(Dispatchers.IO) {
        try {
            picked.outputStream().use { input.copyTo(it) }
            picked.inputStream().use { BackupFile.read(it) }
        } catch (e: Exception) {
            discard()
            throw e
        }
    }

    fun discard() {
        picked.delete()
    }

    /** An episode that was downloaded when the backup was made and isn't on this phone. */
    data class MissingDownload(val episodeId: Long, val automatic: Boolean, val bytes: Long)

    /** Restores the backup last checked with [open], or changes nothing if that fails. */
    suspend fun restore(withSettings: Boolean): List<MissingDownload> = withContext(Dispatchers.IO) {
        val missing = ArrayList<MissingDownload>()
        var values: Map<String, Any> = emptyMap()
        var current: Long? = null
        try {
            db.withTransaction {
                val queue = ArrayList<QueueEntity>()
                picked.inputStream().use { input ->
                    BackupFile.read(input, onSettings = { values = it }) { podcast, episodes ->
                        for ((backup, id, played, onPhone) in restore(podcast, episodes, withSettings)) {
                            backup.queuePosition?.let { if (!played) queue += QueueEntity(id, it, backup.queuedAutomatically) }
                            if (backup.current) current = id
                            if (backup.downloaded && !onPhone) {
                                missing += MissingDownload(id, backup.episode.autoDownloaded, backup.episode.fileSize)
                            }
                        }
                    }
                }
                queueDao.edit { onPhone -> (onPhone + queue.sortedBy { it.position }).distinctBy { it.episodeId } }
            }
        } finally {
            discard()
        }
        settings.restore(values, withSettings)
        // Carry on with the episode from the backup, unless this phone has one in the player.
        current?.let { if (episodeDao.get(settings.current().lastEpisodeId) == null) settings.setLastEpisodeId(it) }
        WidgetUpdater.updateQueue(context)
        missing
    }

    private data class Restored(val backup: BackupEpisode, val id: Long, val played: Boolean, val downloadedOnPhone: Boolean)

    private suspend fun restore(backedUp: BackupPodcast, episodes: List<BackupEpisode>, withSettings: Boolean): List<Restored> {
        val podcast = backedUp.podcast
        val existing = podcastDao.getByFeedUrl(podcast.feedUrl) ?: renewed(podcast)
        val podcastId = if (existing == null) podcastDao.insert(podcast) else {
            podcastDao.update(mergePodcast(existing, podcast, withSettings))
            existing.id
        }
        // "news" and "News" are one folder.
        val folders = folderDao.names().associateBy { it.lowercase() }
        folderDao.insertAll(backedUp.folders.map { FolderEntity(folders[it.lowercase()] ?: it, podcastId) })
        val onPhone = if (existing == null) emptyList() else episodeDao.allForPodcast(podcastId)
        val matches = matchEpisodes(
            onPhone, episodes.distinctBy { it.episode.guid }, otherAddress = existing != null && existing.feedUrl != podcast.feedUrl,
        )
        val (known, unknown) = matches.partition { it.second != null }
        val merged = known.map { (backup, phone) -> backup to mergeEpisode(phone!!, backup.episode) }
        episodeDao.updateAll(merged.map { it.second })
        val ids = episodeDao.insertAll(unknown.map { it.first.episode.copy(podcastId = podcastId, autoDownloaded = false) })
        val restored = merged.map { (backup, e) -> Restored(backup, e.id, e.played, e.downloadState != DownloadState.NONE) } +
            unknown.zip(ids).filter { it.second > 0 }.map { (match, id) -> Restored(match.first, id, match.first.episode.played, false) }
        val bookmarks = bookmarkDao.forPodcast(podcastId).groupBy { it.episodeId }
        bookmarkDao.insertAll(
            restored.flatMap { r -> missingBookmarks(bookmarks[r.id].orEmpty(), r.backup.bookmarks).map { it.copy(id = 0, episodeId = r.id) } }
        )
        return restored
    }

    /** The same private podcast, if its personal link was renewed since the backup. */
    private suspend fun renewed(podcast: PodcastEntity): PodcastEntity? {
        if (!podcast.isPrivate) return null
        val host = podcast.feedUrl.toHttpUrlOrNull()?.host ?: return null
        return podcastDao.subscriptions().singleOrNull {
            it.isPrivate && it.title == podcast.title && it.feedUrl.toHttpUrlOrNull()?.host == host
        }
    }

    /** Fetches the feeds of restored podcasts, which bring back the episodes that weren't in the backup. */
    suspend fun loadFeeds() {
        // Joining a refresh that began before the restore wouldn't include them.
        if (repository.refreshing.value) repository.refreshAll(notify = false)
        repository.refreshAll(notify = false)
    }

    suspend fun download(missing: List<MissingDownload>) = missing.forEach { downloads.enqueue(it.episodeId, it.automatic) }
}
