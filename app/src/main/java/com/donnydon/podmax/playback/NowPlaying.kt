package com.donnydon.podmax.playback

import com.donnydon.podmax.data.Chapter
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * What the playback service is doing, shared in-process with the UI and widgets. Position is
 * refreshed only every few seconds; the UI reads live position from its MediaController.
 */
data class NowPlayingState(
    val episodeId: Long = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val chapters: List<Chapter> = emptyList(),
    val serviceAlive: Boolean = false,
)

class NowPlaying {
    val state = MutableStateFlow(NowPlayingState())
}
