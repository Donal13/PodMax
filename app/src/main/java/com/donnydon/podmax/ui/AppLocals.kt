package com.donnydon.podmax.ui

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.navigation.NavController
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.db.BookmarkEntity
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.db.isPrivate
import com.donnydon.podmax.data.net.PrivateFeeds
import com.donnydon.podmax.data.search.DirectoryEpisode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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
    const val PREVIEW = "preview?url={url}&guid={guid}&title={title}&date={date}"
    const val RECOMMENDED = "recommended/{id}"
    const val EPISODE = "episode/{id}"
    const val PLAYER = "player"
    const val HISTORY = "history"
    const val BOOKMARKS = "bookmarks"
    const val FOLDERS = "folders"
    const val FOLDER = "folder?name={name}"
    const val SETTINGS = "settings"

    fun podcast(id: Long) = "podcast/$id"
    fun episode(id: Long) = "episode/$id"
    fun recommended(id: Long) = "recommended/$id"

    /** Edits a folder, or makes a new one. */
    fun folder(name: String?) = if (name == null) "folder" else "folder?name=" + Uri.encode(name)

    /** Opens any address that leads to a podcast. */
    fun preview(url: String) = "preview?url=" + Uri.encode(url)

    /** Opens an episode found in the directory. */
    fun preview(e: DirectoryEpisode) =
        preview(e.feedUrl) + "&guid=" + Uri.encode(e.guid) + "&title=" + Uri.encode(e.title) + "&date=" + e.pubDate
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

    private fun messageWithUndo(text: String, duration: SnackbarDuration = SnackbarDuration.Short, undo: () -> Unit) {
        uiScope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val r = snackbar.showSnackbar(text, actionLabel = "Undo", duration = duration)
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

    fun removeDownloads(ids: List<Long>) {
        appScope.launch { container.downloads.remove(ids) }
        message(if (ids.size == 1) "Download removed" else "Removed ${ids.size} downloads")
    }

    fun setStarred(id: Long, starred: Boolean) {
        appScope.launch { container.repository.setStarred(id, starred) }
        message(if (starred) "Starred" else "Removed star")
    }

    fun addBookmark(episodeId: Long, positionMs: Long, note: String) {
        val bookmark = BookmarkEntity(episodeId = episodeId, positionMs = positionMs, note = note.trim(), createdAt = System.currentTimeMillis())
        appScope.launch { container.db.bookmarkDao().insertAll(listOf(bookmark)) }
        message("Bookmark saved")
    }

    fun setBookmarkNote(id: Long, note: String) {
        appScope.launch { container.db.bookmarkDao().setNote(id, note.trim()) }
    }

    fun deleteBookmark(bookmark: BookmarkEntity) {
        appScope.launch { container.db.bookmarkDao().delete(bookmark.id) }
        // Longer than usual: a note is the listener's own writing.
        messageWithUndo("Bookmark deleted", SnackbarDuration.Long) {
            appScope.launch {
                // Its podcast may have been unfollowed since.
                if (container.db.episodeDao().get(bookmark.episodeId) != null) container.db.bookmarkDao().insertAll(listOf(bookmark))
            }
        }
    }

    /** Shares a bookmark as text: the note, what it's from and when. */
    fun share(bookmark: BookmarkEntity, episodeTitle: String, podcastTitle: String) = shareText(
        listOfNotNull(bookmark.note.ifBlank { null }, "$episodeTitle — $podcastTitle, at ${Format.clock(bookmark.positionMs)}").joinToString("\n"),
        null,
    )

    fun share(item: EpisodeItem) {
        uiScope.launch {
            val podcast = container.db.podcastDao().get(item.episode.podcastId) ?: return@launch
            val e = item.episode
            // The audio address of a private podcast works for anyone who gets it, on the listener's account.
            val link = if (podcast.isPrivate) PrivateFeeds.shareableLink(e.link.takeIf { it != e.audioUrl }, podcast.feedUrl)
            else e.link ?: e.audioUrl
            shareText("${e.title} — ${item.podcastTitle}", link)
        }
    }

    /** Shares a podcast's feed, or for a private one just its name and website. */
    fun share(podcast: PodcastEntity) = shareText(
        podcast.title,
        if (podcast.isPrivate) PrivateFeeds.shareableLink(podcast.link, podcast.feedUrl) else podcast.feedUrl,
    )

    private fun shareText(title: String, link: String?) {
        val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, listOfNotNull(title, link).joinToString("\n"))
        context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun isMetered(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return true
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }
}
