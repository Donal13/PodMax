package com.donnydon.podmax.download

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.donnydon.podmax.data.db.DownloadState
import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.db.PodDatabase
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/** Offline copies of episodes, kept in the app's own storage (removed with the app). */
class Downloads(
    private val context: Context,
    private val db: PodDatabase,
    private val settings: SettingsRepository,
) {
    private val dao get() = db.episodeDao()
    private val limitsMutex = Mutex()

    val directory: File
        get() = (context.getExternalFilesDir("episodes") ?: File(context.filesDir, "episodes")).also { it.mkdirs() }

    /** Downloads an episode. [automatic] ones count towards the listener's limits and may be removed later. */
    suspend fun enqueue(episodeId: Long, automatic: Boolean = false) {
        val episode = dao.get(episodeId) ?: return
        if (episode.downloadState == DownloadState.DONE && episode.downloadPath?.let { File(it).exists() } == true) return
        dao.setDownloadQueued(episodeId, automatic)
        val wifiOnly = settings.current().wifiOnlyDownloads
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_EPISODE_ID to episodeId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                    .setRequiresStorageNotLow(true)
                    .build()
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(workName(episodeId), ExistingWorkPolicy.KEEP, request)
    }

    suspend fun cancel(episodeId: Long) {
        WorkManager.getInstance(context).cancelUniqueWork(workName(episodeId))
        delete(episodeId)
    }

    suspend fun delete(episodeId: Long) = delete(listOf(episodeId))

    suspend fun delete(episodeIds: List<Long>) {
        if (episodeIds.isEmpty()) return
        val paths = episodeIds.mapNotNull { dao.get(it)?.downloadPath }
        // SQLite takes a limited number of parameters per statement.
        episodeIds.chunked(500).forEach { dao.clearDownloads(it) }
        withContext(Dispatchers.IO) {
            paths.forEach { File(it).delete() }
            val prefixes = episodeIds.mapTo(HashSet()) { it.toString() }
            directory.listFiles { f -> f.name.substringBefore('.') in prefixes }?.forEach { it.delete() }
        }
    }

    /** Stops and removes the given downloads, whether they have finished or not. */
    suspend fun remove(episodeIds: List<Long>) {
        val wm = WorkManager.getInstance(context)
        episodeIds.forEach { wm.cancelUniqueWork(workName(it)) }
        delete(episodeIds)
    }

    /** Removes played downloads except starred ones. Returns (removed, kept because starred). */
    suspend fun deletePlayed(): Pair<Int, Int> {
        val (starred, others) = dao.playedDownloads().partition { it.starred }
        delete(others.map { it.id })
        return others.size to starred.size
    }

    suspend fun deleteAll() {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        dao.clearAllDownloads()
        withContext(Dispatchers.IO) { directory.listFiles()?.forEach { it.delete() } }
    }

    // ---- Limits ------------------------------------------------------------------------------

    private suspend fun stored() = dao.storedDownloads(settings.current().lastEpisodeId)

    /** Queues new episodes of a podcast, no more than it may keep. */
    suspend fun enqueueNew(podcast: PodcastEntity, episodes: List<EpisodeEntity>) {
        val keep = podcast.keepDownloads ?: settings.current().keepDownloads
        val newest = episodes.sortedByDescending { it.pubDate }
        for (e in if (keep > 0) newest.take(keep) else newest) enqueue(e.id, automatic = true)
        // Older ones still waiting would be removed as soon as they finished.
        remove(DownloadLimits.outdatedPending(stored(), settings.current().keepDownloads))
    }

    /** Whether an automatic download is worth starting, given the storage limit. */
    suspend fun hasRoomFor(episode: EpisodeEntity): Boolean = DownloadLimits.fits(
        stored(), episode.id, episode.pubDate, episode.fileSize, settings.current().storageCapBytes,
    )

    /**
     * Removes automatic downloads beyond the listener's limits. Called once a download has
     * finished, so older episodes stay available until the newer ones are really there.
     */
    suspend fun enforceLimits() = limitsMutex.withLock {
        val s = settings.current()
        delete(DownloadLimits.overPodcastLimit(stored(), s.keepDownloads))
        delete(DownloadLimits.overStorageCap(stored(), s.storageCapBytes))
    }

    /** Returns the local file for an episode if its download is complete and still on disk. */
    fun localFile(path: String?): File? = path?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }

    companion object {
        const val TAG = "episode-download"
        fun workName(episodeId: Long) = "download-$episodeId"
    }
}
