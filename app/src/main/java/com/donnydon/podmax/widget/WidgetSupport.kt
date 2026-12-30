package com.donnydon.podmax.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.donnydon.podmax.PodMaxApp
import com.donnydon.podmax.playback.MediaIds
import com.donnydon.podmax.playback.PlaybackService
import com.donnydon.podmax.playback.await
import com.donnydon.podmax.ui.MainActivity
import com.donnydon.podmax.work.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Coalesces widget refresh requests so bursts of player events cause one redraw. */
@OptIn(FlowPreview::class)
object WidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val playerRequests = MutableSharedFlow<Context>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val queueRequests = MutableSharedFlow<Context>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    init {
        scope.launch {
            playerRequests.debounce(300).collect { runCatching { PlayerWidget().updateAll(it) } }
        }
        scope.launch {
            queueRequests.debounce(500).collect {
                runCatching { QueueWidget().updateAll(it) }
                runCatching { PlayerWidget().updateAll(it) }
            }
        }
    }

    fun updatePlayer(context: Context) {
        playerRequests.tryEmit(context.applicationContext)
    }

    fun updateQueue(context: Context) {
        queueRequests.tryEmit(context.applicationContext)
    }
}

object WidgetArt {
    suspend fun load(context: Context, url: String?, sizePx: Int = 300): Bitmap? {
        if (url.isNullOrBlank()) return null
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(sizePx)
            .allowHardware(false)
            .build()
        val result = SingletonImageLoader.get(context).execute(request)
        return (result as? SuccessResult)?.image?.toBitmap()
    }
}

/** Runs commands against the playback service from a widget tap. */
object WidgetCommands {
    /** [block] returns whether it started playback. */
    suspend fun run(context: Context, block: (MediaController) -> Boolean) {
        withContext(Dispatchers.Main) {
            val app = context.applicationContext
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val controller = MediaController.Builder(app, token).buildAsync().await(app)
            var startsPlayback = false
            try {
                startsPlayback = block(controller)
            } finally {
                // Stay bound until the service has had time to load the episode and move itself
                // to the foreground; unbinding at once could let it stop before that. Not here,
                // as the next tap on the widget is only handled once this one returns.
                (app as PodMaxApp).container.scope.launch(Dispatchers.Main) {
                    delay(if (startsPlayback) 3_000 else 300)
                    controller.release()
                }
            }
        }
    }

    /**
     * Skips back or forward. Once the service has shut down there's nothing loaded to skip in, so
     * then the last episode starts from there, like it does in the app.
     */
    suspend fun skip(context: Context, forward: Boolean) {
        val container = (context.applicationContext as PodMaxApp).container
        val settings = container.settings.current()
        val last = settings.lastEpisodeId.takeIf { it > 0 }?.let { container.db.episodeDao().get(it) }
        run(context) { c ->
            if (c.mediaItemCount > 0) {
                if (forward) c.seekForward() else c.seekBack()
                return@run false
            }
            if (last == null) return@run false
            val target = last.positionMs + (if (forward) settings.skipForwardSec else -settings.skipBackSec) * 1000L
            val end = if (last.durationMs > 0) last.durationMs - 1000 else Long.MAX_VALUE
            // The service takes a start at 0 for "where I was".
            c.setMediaItem(
                MediaItem.Builder().setMediaId(MediaIds.episode(last.id)).build(),
                target.coerceAtMost(end).coerceAtLeast(1),
            )
            c.prepare()
            c.play()
            true
        }
    }

    fun openPlayerIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction("podmax.open.player")
            .putExtra(Notifications.EXTRA_DESTINATION, Notifications.DEST_PLAYER)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun openAppIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .setAction(Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

class PlayPauseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommands.run(context) { c ->
            if (c.playWhenReady) c.pause() else {
                if (c.playbackState == Player.STATE_IDLE && c.mediaItemCount > 0) c.prepare()
                c.play()
            }
            true
        }
    }
}

class SkipBackAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommands.skip(context, forward = false)
    }
}

class SkipForwardAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommands.skip(context, forward = true)
    }
}

class PlayEpisodeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[EPISODE_ID] ?: return
        WidgetCommands.run(context) { c ->
            if (MediaIds.episodeId(c.currentMediaItem?.mediaId) == id) {
                if (c.playWhenReady) c.pause() else c.play()
            } else {
                c.setMediaItem(MediaItem.Builder().setMediaId(MediaIds.episode(id)).build())
                c.prepare()
                c.play()
            }
            true
        }
    }

    companion object {
        val EPISODE_ID = ActionParameters.Key<Long>("episode_id")
    }
}
