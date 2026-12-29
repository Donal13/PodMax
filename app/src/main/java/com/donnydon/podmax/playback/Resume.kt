package com.donnydon.podmax.playback

/** Where playback picks up again. After a long pause that's a little earlier, to get back into it. */
internal object Resume {
    const val LONG_PAUSE_MS = 5 * 60_000L

    /**
     * Where to start an episode that was left at [savedMs]. A fresh or nearly finished one starts
     * from the beginning, after the intro the listener skips.
     */
    fun start(savedMs: Long, durationMs: Long, pausedForMs: Long, rewindMs: Long, introMs: Long): Long {
        if (savedMs <= 0 || (durationMs > 0 && savedMs > durationMs - 5_000)) return introMs
        return if (pausedForMs >= LONG_PAUSE_MS) rewind(savedMs, rewindMs, introMs) else savedMs
    }

    /** Goes back [rewindMs], but not into the intro. */
    fun rewind(positionMs: Long, rewindMs: Long, introMs: Long): Long =
        (positionMs - rewindMs).coerceAtLeast(minOf(positionMs, introMs))
}
