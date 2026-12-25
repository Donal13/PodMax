package com.donnydon.podmax.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.donnydon.podmax.R
import com.donnydon.podmax.ui.MainActivity

object Notifications {
    const val CHANNEL_NEW_EPISODES = "new_episodes"
    const val CHANNEL_DOWNLOADS = "downloads"
    const val NEW_EPISODES_ID = 2001
    const val DOWNLOAD_BASE_ID = 100_000

    const val EXTRA_DESTINATION = "podmax.destination"
    const val DEST_PLAYER = "player"
    const val DEST_LATEST = "latest"
    const val DEST_DOWNLOADS = "downloads"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_NEW_EPISODES,
                context.getString(R.string.channel_new_episodes),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.channel_new_episodes_desc) }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DOWNLOADS,
                context.getString(R.string.channel_downloads),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = context.getString(R.string.channel_downloads_desc) }
        )
    }

    fun openAppIntent(context: Context, destination: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction("podmax.open.$destination")
            .putExtra(EXTRA_DESTINATION, destination)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            destination.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    private fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** @param episodes pairs of (podcast title, episode title). */
    fun showNewEpisodes(context: Context, episodes: List<Pair<String, String>>) {
        if (!canNotify(context) || episodes.isEmpty()) return
        val title = context.resources.getQuantityString(R.plurals.new_episodes, episodes.size, episodes.size)
        val style = NotificationCompat.InboxStyle()
        episodes.take(6).forEach { (podcast, episode) -> style.addLine("$podcast — $episode") }
        if (episodes.size > 6) style.setSummaryText(context.getString(R.string.and_more, episodes.size - 6))
        val notification = NotificationCompat.Builder(context, CHANNEL_NEW_EPISODES)
            .setSmallIcon(R.drawable.ic_stat_podmax)
            .setContentTitle(title)
            .setContentText(episodes.first().let { "${it.first} — ${it.second}" })
            .setStyle(style)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, DEST_LATEST))
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(NEW_EPISODES_ID, notification)
    }

    fun showDownloadFailed(context: Context, episodeId: Long, title: String) {
        if (!canNotify(context)) return
        val notification = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(context.getString(R.string.download_failed))
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, DEST_DOWNLOADS))
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify((DOWNLOAD_BASE_ID + 50_000 + episodeId % 50_000).toInt(), notification)
    }
}
