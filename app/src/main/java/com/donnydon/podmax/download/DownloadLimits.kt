package com.donnydon.podmax.download

import com.donnydon.podmax.data.db.StoredDownload

/**
 * Decides which downloads to remove to stay within the listener's limits. Only episodes PodMax
 * downloaded by itself are ever chosen; ones downloaded by hand, starred, started or in Up Next
 * always stay.
 */
object DownloadLimits {
    /** Finished automatic downloads beyond the newest N of their podcast. */
    fun overPodcastLimit(all: List<StoredDownload>, defaultKeep: Int): List<Long> =
        beyondLimit(all.filter { it.automatic && it.done }, defaultKeep).filterNot { it.protected }.map { it.id }

    /** Automatic downloads still waiting that newer episodes have already pushed out of the limit. */
    fun outdatedPending(all: List<StoredDownload>, defaultKeep: Int): List<Long> =
        beyondLimit(all.filter { it.automatic }, defaultKeep).filterNot { it.done || it.protected }.map { it.id }

    private fun beyondLimit(downloads: List<StoredDownload>, defaultKeep: Int): List<StoredDownload> =
        downloads.groupBy { it.podcastId }.flatMap { (_, episodes) ->
            val keep = episodes.first().keepDownloads ?: defaultKeep
            if (keep <= 0) emptyList() else episodes.sortedByDescending { it.pubDate }.drop(keep)
        }

    /** What to remove to bring the total under [capBytes]: played episodes first, then the oldest. */
    fun overStorageCap(all: List<StoredDownload>, capBytes: Long): List<Long> {
        if (capBytes <= 0) return emptyList()
        var total = all.filter { it.done }.sumOf { it.bytes }
        val out = ArrayList<Long>()
        for (d in removalOrder(all)) {
            if (total <= capBytes) break
            total -= d.bytes
            out += d.id
        }
        return out
    }

    /**
     * Whether an automatic download of [expectedBytes] could stay once finished. False when the
     * space is taken by newer or protected episodes, so the data isn't spent for nothing.
     */
    fun fits(all: List<StoredDownload>, episodeId: Long, pubDate: Long, expectedBytes: Long, capBytes: Long): Boolean {
        if (capBytes <= 0) return true
        val stays = all.filter { it.done && it.id != episodeId }.sumOf { it.bytes } -
            removalOrder(all).filter { it.id != episodeId && (it.played || it.pubDate < pubDate) }.sumOf { it.bytes }
        return stays + expectedBytes.coerceAtLeast(0) <= capBytes
    }

    private fun removalOrder(all: List<StoredDownload>) = all
        .filter { it.automatic && it.done && !it.protected }
        .sortedWith(compareByDescending<StoredDownload> { it.played }.thenBy { it.pubDate })
}
