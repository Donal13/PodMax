package com.donnydon.podmax.playback

import android.content.ComponentName
import android.content.Context
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PlayerUiState(
    val connected: Boolean = false,
    /** Episode loaded in the player, or -1. */
    val episodeId: Long = -1,
    val isPlaying: Boolean = false,
    /** True while the listener wants audio (playing or buffering). */
    val playWhenReady: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedMs: Long = 0,
    val speed: Float = 1f,
    val error: String? = null,
)

/** The UI's connection to the playback service. Connect while the UI is visible. */
class PlayerConnection(private val context: Context, private val scope: CoroutineScope) {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val pending = ArrayList<(MediaController) -> Unit>()
    private var ticker: Job? = null

    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (c == null || future !== f) {
                c?.release()
                return@addListener
            }
            controller = c
            c.addListener(listener)
            publish()
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    fun release() {
        ticker?.cancel()
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
        _state.value = _state.value.copy(connected = false, isPlaying = false)
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null && c.isConnected) block(c) else {
            pending += block
            if (future == null) connect()
        }
    }

    // ---- Commands ----------------------------------------------------------------------------

    /** Plays an episode, from its saved position unless [startAtMs] is given. */
    fun play(episodeId: Long, startAtMs: Long? = null) = withController { c ->
        if (currentEpisodeId(c) == episodeId) {
            startAtMs?.let { c.seekTo(it) }
            c.play()
            return@withController
        }
        val item = MediaItem.Builder().setMediaId(MediaIds.episode(episodeId)).build()
        // The service takes a start at 0 for "where I was".
        if (startAtMs != null) c.setMediaItem(item, startAtMs.coerceAtLeast(1)) else c.setMediaItem(item)
        c.prepare()
        c.play()
    }

    /** Play/pause for an episode row: toggles if it's loaded, otherwise starts it. */
    fun toggle(episodeId: Long) = withController { c ->
        if (currentEpisodeId(c) == episodeId) {
            if (c.playWhenReady) c.pause() else {
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                c.play()
            }
        } else {
            play(episodeId)
        }
    }

    /** Play/pause whatever is current; resumes the last episode when nothing is loaded. */
    fun playPause() = withController { c ->
        if (c.playWhenReady) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE && c.mediaItemCount > 0) c.prepare()
            c.play()
        }
    }

    fun pause() = withController { it.pause() }
    fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs.coerceAtLeast(0)) }
    fun skipBack() = withController { it.seekBack() }
    fun skipForward() = withController { it.seekForward() }
    fun setSpeed(speed: Float) = withController { it.setPlaybackSpeed(speed) }
    fun stop() = withController {
        it.stop()
        it.clearMediaItems()
    }

    // ---- State -------------------------------------------------------------------------------

    private fun currentEpisodeId(c: MediaController): Long =
        MediaIds.episodeId(c.currentMediaItem?.mediaId) ?: -1

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            publish()
        }
    }

    private fun publish() {
        val c = controller ?: return
        val error: PlaybackException? = c.playerError
        _state.value = PlayerUiState(
            connected = c.isConnected,
            episodeId = currentEpisodeId(c),
            isPlaying = c.isPlaying,
            playWhenReady = c.playWhenReady && c.playbackState != Player.STATE_ENDED,
            isBuffering = c.playbackState == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.takeIf { it > 0 } ?: 0,
            bufferedMs = c.bufferedPosition.coerceAtLeast(0),
            speed = c.playbackParameters.speed,
            error = error?.let { describe(it) },
        )
        if (c.isPlaying) startTicker() else ticker?.cancel()
    }

    private fun startTicker() {
        if (ticker?.isActive == true) return
        ticker = scope.launch {
            while (isActive) {
                delay(500)
                val c = controller ?: break
                if (!c.isPlaying) break
                _state.value = _state.value.copy(
                    positionMs = c.currentPosition.coerceAtLeast(0),
                    bufferedMs = c.bufferedPosition.coerceAtLeast(0),
                    durationMs = c.duration.takeIf { it > 0 } ?: _state.value.durationMs,
                )
            }
        }
    }

    private fun describe(e: PlaybackException): String = when (e.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "No connection. Check your network and try again."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "The podcast host couldn't provide this episode."
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "The episode file is missing."
        else -> "This episode can't be played (${e.errorCodeName})."
    }
}

/** Awaits a Guava future without blocking. */
suspend fun <T> ListenableFuture<T>.await(context: Context): T = suspendCancellableCoroutine { cont ->
    addListener({
        try {
            cont.resume(get())
        } catch (e: Exception) {
            cont.resumeWithException(e.cause ?: e)
        }
    }, ContextCompat.getMainExecutor(context))
    cont.invokeOnCancellation { cancel(false) }
}
