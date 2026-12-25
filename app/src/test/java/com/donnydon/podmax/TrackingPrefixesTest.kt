package com.donnydon.podmax

import com.donnydon.podmax.data.PodcastRepository
import com.donnydon.podmax.data.net.TrackingPrefixes
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackingPrefixesTest {
    @Test
    fun stripsChainedSpotifyAndPodtracPrefixes() {
        val url = "https://prfx.byspotify.com/e/play.podtrac.com/npr-510318/npr.simplecastaudio.com/abc/episodes/def/audio/128/default.mp3?aid=rss_feed"
        assertEquals("http://npr.simplecastaudio.com/abc/episodes/def/audio/128/default.mp3?aid=rss_feed", TrackingPrefixes.strip(url))
    }

    @Test
    fun stripsOp3WithEmbeddedSchemeAndPodscribe() {
        val url = "https://op3.dev/e/https://pscrb.fm/rss/p/https://cdn.changelog.com/uploads/podcast/694/the-changelog-694.mp3"
        assertEquals("https://cdn.changelog.com/uploads/podcast/694/the-changelog-694.mp3", TrackingPrefixes.strip(url))
    }

    @Test
    fun stripsPodtracRedirectAndChartable() {
        assertEquals(
            "http://traffic.libsyn.com/show/ep1.mp3",
            TrackingPrefixes.strip("https://dts.podtrac.com/redirect.mp3/chtbl.com/track/ABC123/traffic.libsyn.com/show/ep1.mp3"),
        )
    }

    @Test
    fun leavesOrdinaryUrlsAlone() {
        val url = "https://traffic.megaphone.fm/ABC123.mp3?updated=1"
        assertEquals(url, TrackingPrefixes.strip(url))
    }

    @Test
    fun normalizesPodcastAppLinks() {
        assertEquals("https://feeds.example.com/rss", PodcastRepository.normalizeFeedUrl("itpc://feeds.example.com/rss"))
        assertEquals("https://feeds.example.com/rss", PodcastRepository.normalizeFeedUrl("feed://https://feeds.example.com/rss"))
        assertEquals("https://example.com/feed.xml", PodcastRepository.normalizeFeedUrl("example.com/feed.xml"))
        assertEquals("http://example.com/feed.xml", PodcastRepository.normalizeFeedUrl("http://example.com/feed.xml"))
    }
}
