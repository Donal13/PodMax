package com.donnydon.podmax.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.updateAll
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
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
    suspend fun run(context: Context, startsPlayback: Boolean, block: (MediaController) -> Unit) {
        withContext(Dispatchers.Main) {
            val app = context.applicationContext
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val controller = MediaController.Builder(app, token).buildAsync().await(app)
            try {
                block(controller)
                // Stay bound until the service has had time to load the episode and move itself
                // to the foreground; unbinding at once could let it stop before that.
                if (startsPlayback) delay(3_000) else delay(300)
            } finally {
                controller.release()
            }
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
        WidgetCommands.run(context, startsPlayback = true) { c ->
            if (c.playWhenReady) c.pause() else {
                if (c.playbackState == androidx.media3.common.Player.STATE_IDLE && c.mediaItemCount > 0) c.prepare()
                c.play()
            }
        }
    }
}

class SkipBackAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommands.run(context, startsPlayback = false) { it.seekBack() }
    }
}

class SkipForwardAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        WidgetCommands.run(context, startsPlayback = false) { it.seekForward() }
    }
}

class PlayEpisodeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[EPISODE_ID] ?: return
        WidgetCommands.run(context, startsPlayback = true) { c ->
            if (MediaIds.episodeId(c.currentMediaItem?.mediaId) == id) {
                if (c.playWhenReady) c.pause() else c.play()
            } else {
                c.setMediaItem(androidx.media3.common.MediaItem.Builder().setMediaId(MediaIds.episode(id)).build())
                c.prepare()
                c.play()
            }
        }
    }

    companion object {
        val EPISODE_ID = ActionParameters.Key<Long>("episode_id")
    }
}
