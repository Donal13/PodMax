package com.donnydon.podmax

import com.donnydon.podmax.data.db.StoredDownload
import com.donnydon.podmax.download.DownloadLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadLimitsTest {
    /** An unprotected, finished automatic download; the id doubles as its age rank (higher is newer). */
    private fun auto(id: Long, podcast: Long = 1, keep: Int? = null, bytes: Long = 100) = StoredDownload(
        id, podcast, pubDate = id, played = false, bytes = bytes, automatic = true, done = true,
        protected = false, keepDownloads = keep,
    )

    @Test
    fun keepsTheNewestPerPodcast() {
        val all = (1L..4L).map { auto(it) } + (11L..14L).map { auto(it, podcast = 2, keep = 1) }
        assertEquals(setOf(1L, 2L, 11L, 12L, 13L), DownloadLimits.overPodcastLimit(all, 2).toSet())
    }

    @Test
    fun zeroKeepsEverythingEvenAgainstTheDefault() {
        assertEquals(emptyList<Long>(), DownloadLimits.overPodcastLimit((1L..9L).map { auto(it) }, 0))
        assertEquals(emptyList<Long>(), DownloadLimits.overPodcastLimit((1L..9L).map { auto(it, keep = 0) }, 1))
    }

    @Test
    fun neverTouchesManualOrProtectedDownloads() {
        val all = listOf(auto(1).copy(automatic = false), auto(2).copy(protected = true), auto(3), auto(4))
        assertEquals(listOf(3L), DownloadLimits.overPodcastLimit(all, 1))
        assertEquals(listOf(3L, 4L), DownloadLimits.overStorageCap(all, 1))
    }

    @Test
    fun oldFilesStayUntilNewerOnesHaveArrived() {
        val all = listOf(auto(1), auto(2), auto(3).copy(done = false))
        assertEquals(emptyList<Long>(), DownloadLimits.overPodcastLimit(all, 2))
        assertEquals(emptyList<Long>(), DownloadLimits.outdatedPending(all, 2))
        // A waiting download that newer ones have overtaken is dropped.
        assertEquals(listOf(1L), DownloadLimits.outdatedPending(listOf(auto(1).copy(done = false), auto(2), auto(3)), 2))
    }

    @Test
    fun capRemovesPlayedThenOldest() {
        val all = listOf(auto(1), auto(2), auto(3).copy(played = true), auto(4))
        assertEquals(emptyList<Long>(), DownloadLimits.overStorageCap(all, 400))
        assertEquals(listOf(3L), DownloadLimits.overStorageCap(all, 399))
        assertEquals(listOf(3L, 1L), DownloadLimits.overStorageCap(all, 200))
        assertEquals(emptyList<Long>(), DownloadLimits.overStorageCap(all, 0))
    }

    @Test
    fun skipsDownloadsThatCouldNotStay() {
        val full = listOf(auto(5), auto(6), auto(7).copy(automatic = false))
        assertTrue(DownloadLimits.fits(full, 8, pubDate = 8, expectedBytes = 100, capBytes = 300))
        // Older than everything that could make room.
        assertFalse(DownloadLimits.fits(full, 1, pubDate = 1, expectedBytes = 100, capBytes = 300))
        assertFalse(DownloadLimits.fits(full, 8, pubDate = 8, expectedBytes = 250, capBytes = 300))
        assertTrue(DownloadLimits.fits(full, 1, pubDate = 1, expectedBytes = 250, capBytes = 0))
    }
}
