package com.donnydon.podmax.playback

import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

sealed interface SleepState {
    data object Off : SleepState
    data class Countdown(val remainingMs: Long) : SleepState
    data object EndOfEpisode : SleepState
}

/**
 * Sleep timer. The countdown only runs while audio is playing, and the last few seconds fade
 * the volume out before pausing. Lives on the main thread.
 */
class SleepTimer(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<SleepState>(SleepState.Off)
    val state: StateFlow<SleepState> = _state.asStateFlow()

    private var player: Player? = null
    private var job: Job? = null

    fun attach(player: Player) {
        this.player = player
    }

    fun detach() {
        player?.volume = 1f
        player = null
    }

    fun start(minutes: Int) {
        _state.value = SleepState.Countdown(minutes * 60_000L)
        runCountdown()
    }

    fun extend(minutes: Int) {
        when (val s = _state.value) {
            is SleepState.Countdown -> {
                _state.value = SleepState.Countdown(s.remainingMs + minutes * 60_000L)
                player?.volume = 1f
            }
            else -> start(minutes)
        }
    }

    fun startEndOfEpisode() {
        job?.cancel()
        player?.volume = 1f
        _state.value = SleepState.EndOfEpisode
    }

    fun cancel() {
        job?.cancel()
        player?.volume = 1f
        _state.value = SleepState.Off
    }

    /** Called when an episode finishes. Returns true when playback should stop there. */
    fun onEpisodeEnded(): Boolean {
        if (_state.value == SleepState.EndOfEpisode) {
            _state.value = SleepState.Off
            return true
        }
        return false
    }

    private fun runCountdown() {
        job?.cancel()
        job = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val s = _state.value as? SleepState.Countdown ?: break
                val p = player
                if (p == null || !p.isPlaying) continue
                val remaining = s.remainingMs - TICK_MS
                if (remaining <= 0) {
                    p.pause()
                    p.volume = 1f
                    _state.value = SleepState.Off
                    break
                }
                _state.value = SleepState.Countdown(remaining)
                p.volume = if (remaining < FADE_MS) (remaining.toFloat() / FADE_MS).coerceIn(0.05f, 1f) else 1f
            }
        }
    }

    private companion object {
        const val TICK_MS = 1000L
        const val FADE_MS = 15_000L
    }
}
