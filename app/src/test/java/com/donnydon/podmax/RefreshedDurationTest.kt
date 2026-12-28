package com.donnydon.podmax

import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.refreshedDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshedDurationTest {
    private val episode = EpisodeEntity(podcastId = 1, guid = "g", title = "t", audioUrl = "https://example.com/a.mp3")

    @Test
    fun keepsMeasuredLengthOnceStarted() {
        val inProgress = episode.copy(durationMs = 948_000, positionMs = 16_000, lastPlayedAt = 1)
        assertEquals(948_000, refreshedDuration(inProgress, 885_000))
    }

    @Test
    fun keepsMeasuredLengthAfterHistoryIsCleared() {
        val inProgress = episode.copy(durationMs = 948_000, positionMs = 16_000, lastPlayedAt = 0)
        assertEquals(948_000, refreshedDuration(inProgress, 885_000))
    }

    @Test
    fun takesFeedCorrectionsBeforeFirstPlay() {
        assertEquals(900_000, refreshedDuration(episode.copy(durationMs = 885_000), 900_000))
    }

    @Test
    fun fillsInAndNeverDropsAKnownLength() {
        assertEquals(885_000, refreshedDuration(episode.copy(positionMs = 5_000), 885_000))
        assertEquals(885_000, refreshedDuration(episode.copy(durationMs = 885_000), 0))
        assertEquals(0, refreshedDuration(episode, -1))
    }
}
