package com.donnydon.podmax.playback

import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * The session's player. Skip back/forward use the listener's chosen durations (which can change
 * at any time), and "next"/"previous" from any source map to skipping within the episode.
 */
@UnstableApi
class PodPlayer(
    player: Player,
    private val skipBackMs: () -> Long,
    private val skipForwardMs: () -> Long,
) : ForwardingPlayer(player) {

    override fun getSeekBackIncrement(): Long = skipBackMs()

    override fun getSeekForwardIncrement(): Long = skipForwardMs()

    override fun seekBack() {
        seekTo((currentPosition - skipBackMs()).coerceAtLeast(0))
    }

    override fun seekForward() {
        var target = currentPosition + skipForwardMs()
        val d = duration
        if (d != C.TIME_UNSET && d > 0) target = target.coerceAtMost(d - 1000).coerceAtLeast(0)
        seekTo(target)
    }

    override fun seekToNext() = seekForward()

    override fun seekToPrevious() = seekBack()
}
