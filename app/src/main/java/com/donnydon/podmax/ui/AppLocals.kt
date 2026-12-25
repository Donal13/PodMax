package com.donnydon.podmax.ui

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavController
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.db.EpisodeItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.net.URLEncoder

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No container") }
val LocalNav = staticCompositionLocalOf<NavController> { error("No nav controller") }
val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> { error("No snackbar host") }
val LocalActions = staticCompositionLocalOf<EpisodeActions> { error("No actions") }

object Routes {
    const val LIBRARY = "library"
    const val LATEST = "latest"
    const val QUEUE = "queue"
    const val DOWNLOADS = "downloads"
    const val DISCOVER = "discover"
    const val PODCAST = "podcast/{id}"
    const val PREVIEW = "preview?url={url}"
    const val EPISODE = "episode/{id}"
    const val PLAYER = "player"
    const val HISTORY = "history"
    const val SETTINGS = "settings"

    fun podcast(id: Long) = "podcast/$id"
    fun episode(id: Long) = "episode/$id"
    fun preview(url: String) = "preview?url=" + URLEncoder.encode(url, "UTF-8")
}

/** Everything a list row or detail screen can do with an episode. */
class EpisodeActions(
    private val context: Context,
    private val container: AppContainer,
    private val uiScope: CoroutineScope,
    private val snackbar: SnackbarHostState,
    private val nav: NavController,
) {
    private val appScope get() = container.scope

    fun message(text: String) {
        uiScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(text, duration = SnackbarDuration.Short)
        }
    }

    private fun messageWithUndo(text: String, undo: () -> Unit) {
        uiScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(text, actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (r == SnackbarResult.ActionPerformed) undo()
        }
    }

    fun togglePlay(id: Long) = container.player.toggle(id)
    fun play(id: Long, atMs: Long? = null) = container.player.play(id, atMs)

    fun open(id: Long) = nav.navigate(Routes.episode(id))
    fun openPodcast(id: Long) = nav.navigate(Routes.podcast(id))

    fun download(id: Long) {
        appScope.launch { container.downloads.enqueue(id) }
        val wifiOnly = container.settings.settings.value.wifiOnlyDownloads
        if (wifiOnly && isMetered()) message("Will download when you're on Wi-Fi") else message("Downloading")
    }

    fun cancelDownload(id: Long) {
        appScope.launch { container.downloads.cancel(id) }
    }

    fun deleteDownload(id: Long) {
        appScope.launch { container.downloads.delete(id) }
        message("Download removed")
    }

    fun queueNext(id: Long) {
        appScope.launch { container.repository.addToQueueNext(id) }
        message("Playing next")
    }

    fun queueLast(id: Long) {
        appScope.launch { container.repository.addToQueueEnd(id) }
        message("Added to Up Next")
    }

    fun removeFromQueue(id: Long) {
        uiScope.launch {
            val order = container.db.queueDao().all().map { it.episodeId }
            container.repository.removeFromQueue(id)
            messageWithUndo("Removed from Up Next") {
                appScope.launch { container.repository.reorderQueue(order) }
            }
        }
    }

    fun setPlayed(id: Long, played: Boolean) {
        appScope.launch { container.repository.setPlayed(listOf(id), played) }
        message(if (played) "Marked as played" else "Marked as unplayed")
    }

    fun setStarred(id: Long, starred: Boolean) {
        appScope.launch { container.repository.setStarred(id, starred) }
        message(if (starred) "Starred" else "Removed star")
    }

    fun share(item: EpisodeItem) {
        val link = item.episode.link ?: item.episode.audioUrl
        val text = "${item.episode.title} — ${item.podcastTitle}\n$link"
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun isMetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
