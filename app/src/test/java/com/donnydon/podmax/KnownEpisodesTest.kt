package com.donnydon.podmax

import com.donnydon.podmax.data.KnownEpisodes
import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.feed.ParsedEpisode
import com.donnydon.podmax.data.feed.ParsedFeed
import com.donnydon.podmax.data.isSamePodcast
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownEpisodesTest {
    private fun stored(id: Long, guid: String, title: String = "Episode $id") =
        EpisodeEntity(id = id, podcastId = 1, guid = guid, title = title, audioUrl = guid)

    private fun fetched(guid: String, title: String = "x", audioUrl: String = guid) = ParsedEpisode(
        guid, title, "", audioUrl, null, 0, 0, 0, null, null, null, null, null, null,
    )

    private fun feed(title: String, vararg episodes: ParsedEpisode) =
        ParsedFeed(title, "", "", null, null, null, episodes.toList())

    @Test
    fun matchesGuidsFirst() {
        val e = fetched("ep-1", audioUrl = "https://cdn/1.mp3?token=new")
        assertEquals(7L, KnownEpisodes(listOf(stored(7, "ep-1")), listOf(e)).find(e)?.id)
    }

    @Test
    fun matchesResignedAudioWithoutGuid() {
        val e = fetched("https://cdn/1.mp3?token=new")
        val old = stored(7, "https://cdn/1.mp3?token=old")
        val known = KnownEpisodes(listOf(old), listOf(e))
        assertEquals(7L, known.find(e)?.id)
        assertEquals(old.guid, known.guidFor(e, old))
    }

    @Test
    fun keepsEpisodesServedFromOnePathApart() {
        val one = fetched("https://host/play.php?id=1")
        val two = fetched("https://host/play.php?id=2")
        val known = KnownEpisodes(listOf(stored(7, "https://host/play.php?id=1")), listOf(one, two))
        assertEquals(7L, known.find(one)?.id)
        assertNull(known.find(two))
    }

    @Test
    fun matchesTitlesOnlyAfterALinkChange() {
        val old = stored(7, "public-1", "The Big One")
        val e = fetched("member-1", "The big one ", "https://cdn/1.mp3")
        assertNull(KnownEpisodes(listOf(old), listOf(e)).find(e))
        val known = KnownEpisodes(listOf(old), listOf(e), matchTitles = true)
        assertEquals(7L, known.find(e)?.id)
        assertEquals("member-1", known.guidFor(e, old))
    }

    @Test
    fun doesNotGuessBetweenEqualTitles() {
        val a = fetched("m-1", "Bonus", "a")
        val b = fetched("m-2", "Bonus", "b")
        val known = KnownEpisodes(listOf(stored(7, "p-1", "Bonus")), listOf(a, b), matchTitles = true)
        assertNull(known.find(a))
        assertNull(known.find(b))
    }

    @Test
    fun recognisesTheSamePodcast() {
        val known = (1L..5L).map { stored(it, "p-$it") }
        assertTrue(isSamePodcast("My Show", known, feed("my show", fetched("z"))))
        assertTrue(isSamePodcast("My Show", known, feed("My Show (Ad-Free)", fetched("p-2"))))
        assertTrue(
            isSamePodcast("My Show", known, feed("Members", fetched("a", "Episode 1"), fetched("b", "Episode 2"), fetched("c", "Episode 3")))
        )
        assertFalse(isSamePodcast("My Show", known, feed("Other", fetched("a", "Episode 1"), fetched("b"), fetched("c"))))
        assertFalse(isSamePodcast("My Show", known, feed("Other")))
        assertTrue(isSamePodcast("My Show", emptyList(), feed("Other")))
    }
}
