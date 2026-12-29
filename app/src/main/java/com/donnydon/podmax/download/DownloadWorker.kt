package com.donnydon.podmax.download

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.donnydon.podmax.PodMaxApp
import com.donnydon.podmax.R
import com.donnydon.podmax.data.db.DownloadState
import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.net.HttpStatusException
import com.donnydon.podmax.data.net.TrackingPrefixes
import com.donnydon.podmax.work.Notifications
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val container get() = (applicationContext as PodMaxApp).container

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_EPISODE_ID, -1)
        val dao = container.db.episodeDao()
        val item = dao.item(id) ?: return Result.failure()
        val title = item.episode.title
        if (item.episode.autoDownloaded && !container.downloads.hasRoomFor(item.episode)) {
            // The storage limit is used up by newer episodes or ones the listener chose to keep.
            container.downloads.delete(id)
            return Result.success()
        }
        // Long downloads run as a foreground service when Android allows it; if it doesn't (the
        // app is in the background), the download still runs and resumes on retry if stopped.
        runCatching { setForeground(foregroundInfo(id, title, 0, 0)) }

        val dir = container.downloads.directory
        val ext = extensionFor(item.episode.audioUrl, item.episode.mimeType)
        val target = File(dir, "$id.$ext")
        val part = File(dir, "$id.$ext.part")

        return try {
            try {
                download(id, title, item.episode.audioUrl, part)
            } catch (e: HttpStatusException) {
                // Private feeds hand out links that expire. Ask the feed for the current one.
                val fresh = if (e.isDeadLink) container.repository.freshAudioUrl(id, item.episode.audioUrl) else null
                download(id, title, fresh ?: throw e, part)
            }
            if (!part.renameTo(target)) throw IOException("Could not save the file")
            val updated = dao.finishIfActive(
                id, DownloadState.DONE, target.length(), target.absolutePath, System.currentTimeMillis(),
            )
            if (updated == 0) target.delete() // cancelled at the last moment
            else container.downloads.enforceLimits()
            Result.success()
        } catch (e: IOException) {
            if (isStopped) return Result.retry()
            if (runAttemptCount < 4) {
                dao.finishIfActive(id, DownloadState.QUEUED, part.length(), null, 0)
                Result.retry()
            } else {
                part.delete()
                dao.finishIfActive(id, DownloadState.FAILED, 0, null, 0)
                Notifications.showDownloadFailed(applicationContext, id, title)
                Result.failure()
            }
        }
    }

    private suspend fun download(id: Long, title: String, audioUrl: String, part: File) = withContext(Dispatchers.IO) {
        val url = if (container.settings.current().skipTrackingRedirects) TrackingPrefixes.strip(audioUrl) else audioUrl
        val dao = container.db.episodeDao()
        var have = if (part.exists()) part.length() else 0L
        val request = Request.Builder().url(url).apply {
            if (have > 0) header("Range", "bytes=$have-")
        }.build()
        Http.downloadClient.newCall(request).execute().use { response ->
            if (response.code == 416) {
                // Already complete.
                return@withContext
            }
            if (!response.isSuccessful) throw HttpStatusException(response.code, "HTTP ${response.code}")
            val append = response.code == 206 && have > 0
            if (!append) have = 0
            val body = response.body!!
            val total = body.contentLength().let { if (it > 0) it + have else -1L }
            if (total > 0) dao.setFileSize(id, total)
            var lastUpdate = 0L
            FileOutputStream(part, append).use { out ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var written = have
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (isStopped) throw IOException("Stopped")
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        written += n
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastUpdate > 750) {
                            lastUpdate = now
                            if (dao.updateProgressIfActive(id, written) == 0) {
                                // Cancelled by the user.
                                WorkManager.getInstance(applicationContext).cancelWorkById(this@DownloadWorker.id)
                                throw IOException("Cancelled")
                            }
                            runCatching { setForeground(foregroundInfo(id, title, written, total)) }
                        }
                    }
                }
            }
        }
    }

    private fun foregroundInfo(episodeId: Long, title: String, done: Long, total: Long): ForegroundInfo {
        val ctx = applicationContext
        val progress = if (total > 0) ((done * 100) / total).toInt() else 0
        val notification = NotificationCompat.Builder(ctx, Notifications.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(ctx.getString(R.string.downloading))
            .setContentText(title)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setProgress(100, progress, total <= 0)
            .setContentIntent(Notifications.openAppIntent(ctx, Notifications.DEST_DOWNLOADS))
            .build()
        val notificationId = (Notifications.DOWNLOAD_BASE_ID + (episodeId % 100_000)).toInt()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_EPISODE_ID = "episode_id"
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "oga", "opus", "mp4", "m4v", "wav", "flac", "webm", "mov")

        fun extensionFor(url: String, mime: String?): String {
            val path = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            val ext = path.substringAfterLast('.', "").lowercase()
            if (ext in AUDIO_EXTENSIONS) return ext
            return when {
                mime == null -> "mp3"
                mime.contains("mp4") || mime.contains("m4a") || mime.contains("aac") -> "m4a"
                mime.contains("ogg") || mime.contains("opus") -> "ogg"
                mime.contains("video") -> "mp4"
                else -> "mp3"
            }
        }
    }
}
