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
import com.donnydon.podmax.data.db.PodDatabase
import com.donnydon.podmax.data.settings.SettingsRepository
import kotlinx.coroutines.Dispatchers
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

    val directory: File
        get() = (context.getExternalFilesDir("episodes") ?: File(context.filesDir, "episodes")).also { it.mkdirs() }

    suspend fun enqueue(episodeId: Long) {
        val episode = dao.get(episodeId) ?: return
        if (episode.downloadState == DownloadState.DONE && episode.downloadPath?.let { File(it).exists() } == true) return
        dao.setDownload(episodeId, DownloadState.QUEUED, 0, null)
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

    suspend fun delete(episodeId: Long) {
        val episode = dao.get(episodeId)
        dao.setDownload(episodeId, DownloadState.NONE, 0, null)
        withContext(Dispatchers.IO) {
            episode?.downloadPath?.let { File(it).delete() }
            directory.listFiles { f -> f.name.startsWith("$episodeId.") }?.forEach { it.delete() }
        }
    }

    suspend fun deletePlayed(): Int {
        val played = dao.playedDownloads()
        played.forEach { delete(it.id) }
        return played.size
    }

    suspend fun deleteAll() {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
        dao.downloaded().forEach { delete(it.id) }
        withContext(Dispatchers.IO) { directory.listFiles()?.forEach { it.delete() } }
    }

    /** Returns the local file for an episode if its download is complete and still on disk. */
    fun localFile(path: String?): File? = path?.let { File(it) }?.takeIf { it.exists() && it.length() > 0 }

    companion object {
        const val TAG = "episode-download"
        fun workName(episodeId: Long) = "download-$episodeId"
    }
}
