package com.donnydon.podmax

import com.donnydon.podmax.playback.Resume
import org.junit.Assert.assertEquals
import org.junit.Test

class ResumeTest {
    private val long = Resume.LONG_PAUSE_MS

    private fun start(saved: Long, paused: Long = long, rewind: Long = 10_000, intro: Long = 0, duration: Long = 600_000) =
        Resume.start(saved, duration, paused, rewind, intro)

    @Test
    fun goesBackAfterALongPause() {
        assertEquals(90_000, start(100_000))
        assertEquals(100_000, start(100_000, paused = long - 1))
        assertEquals(100_000, start(100_000, rewind = 0))
        assertEquals(0, start(4_000))
    }

    @Test
    fun staysOutOfTheIntro() {
        assertEquals(30_000, start(35_000, intro = 30_000))
        // Someone who went into the intro on purpose stays there.
        assertEquals(20_000, start(20_000, intro = 30_000))
        assertEquals(90_000, start(100_000, intro = 30_000))
    }

    @Test
    fun startsFreshAndFinishedEpisodesAfterTheIntro() {
        assertEquals(0, start(0))
        assertEquals(30_000, start(0, intro = 30_000))
        assertEquals(30_000, start(598_000, intro = 30_000))
        // An unknown length can't be nearly finished.
        assertEquals(588_000, start(598_000, duration = 0))
    }
}
