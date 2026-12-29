package com.donnydon.podmax

import com.donnydon.podmax.data.db.FeedError
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.db.isPrivate
import com.donnydon.podmax.data.feed.FeedParser
import com.donnydon.podmax.data.feed.Opml
import com.donnydon.podmax.data.feedProblem
import com.donnydon.podmax.data.net.FeedLogin
import com.donnydon.podmax.data.net.FeedLoginInterceptor
import com.donnydon.podmax.data.net.HostLogin
import com.donnydon.podmax.data.net.PrivateFeeds
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class PrivateFeedsTest {
    private val patreon = "https://www.patreon.com/rss/someshow?auth=AbC123&show=99"

    @Test
    fun recognisesPersonalAddresses() {
        assertTrue(PrivateFeeds.looksPrivate(patreon))
        assertTrue(PrivateFeeds.looksPrivate("https://someshow.supportingcast.fm/content/abc.rss"))
        assertTrue(PrivateFeeds.looksPrivate("https://api.substack.com/feed/podcast/1/private/abc.rss"))
        assertTrue(PrivateFeeds.looksPrivate("https://example.com/feed?token=abc"))
        assertTrue(PrivateFeeds.looksPrivate("https://me:pw@example.com/feed"))
    }

    @Test
    fun leavesPublicAddressesAlone() {
        assertFalse(PrivateFeeds.looksPrivate("https://feeds.megaphone.fm/show"))
        assertFalse(PrivateFeeds.looksPrivate("https://example.com/?feed=podcast&format=rss"))
        assertFalse(PrivateFeeds.looksPrivate("https://notpatreon.com/feed"))
        assertFalse(PrivateFeeds.looksPrivate("not an address"))
    }

    @Test
    fun listenerCanOverrule() {
        assertFalse(PodcastEntity(feedUrl = patreon, title = "t", privateFeed = false).isPrivate)
        assertTrue(PodcastEntity(feedUrl = "https://example.com/rss", title = "t", privateFeed = true).isPrivate)
        assertTrue(PodcastEntity(feedUrl = "https://example.com/rss", title = "t", username = "me").isPrivate)
    }

    @Test
    fun neverSharesOrShowsTheSecret() {
        assertNull(PrivateFeeds.shareableLink(patreon, patreon))
        assertNull(PrivateFeeds.shareableLink("https://cdn.example.com/1.mp3?token=x", patreon))
        assertNull(PrivateFeeds.shareableLink(null, patreon))
        assertEquals(
            "https://www.patreon.com/posts/episode-1",
            PrivateFeeds.shareableLink("https://www.patreon.com/posts/episode-1", patreon),
        )
        assertEquals("https://www.patreon.com/…", PrivateFeeds.display(patreon))
        assertEquals("https://example.com/rss", PrivateFeeds.display("https://example.com/rss"))
    }

    @Test
    fun splitsAndJoinsLogins() {
        val (url, login) = FeedLogin.split("https://me%40mail.com:p%3Aw@example.com/feed?x=1")
        assertEquals("https://example.com/feed?x=1", url)
        assertEquals(FeedLogin("me@mail.com", "p:w"), login)
        assertEquals(url to login, FeedLogin.split(FeedLogin.join(url, login)))
        assertEquals("https://example.com/feed" to null, FeedLogin.split("https://example.com/feed"))
    }

    @Test
    fun loginsOnlyGoToTheirOwnHostOverHttps() {
        val login = HostLogin.forFeed("https://www.example.com/feed", FeedLogin("me", "pw"))!!
        val interceptor = FeedLoginInterceptor()
        assertNotNull(interceptor.headerFor("https://example.com/1.mp3".toHttpUrl(), login))
        assertNull(interceptor.headerFor("http://www.example.com/feed".toHttpUrl(), login))
        assertNull(interceptor.headerFor("https://cdn.other.com/1.mp3".toHttpUrl(), login))
        assertNull(interceptor.headerFor("https://example.com/1.mp3".toHttpUrl(), null))
        interceptor.known = listOf(login)
        assertNotNull(interceptor.headerFor("https://example.com/1.mp3".toHttpUrl(), null))
        assertNull(interceptor.headerFor("https://evilexample.com/1.mp3".toHttpUrl(), null))
    }

    @Test
    fun loginsSurviveOpml() {
        val out = ByteArrayOutputStream()
        Opml.write(
            listOf(PodcastEntity(feedUrl = "https://example.com/feed", title = "t", username = "me", password = "p&w")), out,
        )
        val url = Opml.read(out.toByteArray().inputStream()).single().feedUrl
        assertEquals("https://example.com/feed" to FeedLogin("me", "p&w"), FeedLogin.split(url))
    }

    @Test
    fun readsItunesBlock() {
        fun unlisted(block: String) = FeedParser().parse(
            """<rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel><title>T</title>$block</channel></rss>"""
                .byteInputStream(),
        ).unlisted
        assertTrue(unlisted("<itunes:block>Yes</itunes:block>"))
        assertFalse(unlisted("<itunes:block>no</itunes:block>"))
        assertFalse(unlisted(""))
    }

    @Test
    fun reportsRefusedPrivateFeedsAtOnceAndOthersOnlyWhenTheyPersist() {
        val day = 86_400_000L
        val private = PodcastEntity(feedUrl = patreon, title = "t", feedErrorSince = 10 * day)
        val public = private.copy(feedUrl = "https://example.com/rss")
        assertNull(private.feedProblem(10 * day))
        assertTrue(private.copy(feedErrorCode = 403).feedProblem(10 * day)!!.needsNewLink)
        assertNull(private.copy(feedErrorCode = 503).feedProblem(11 * day))
        assertFalse(private.copy(feedErrorCode = 503).feedProblem(13 * day)!!.needsNewLink)
        assertNull(public.copy(feedErrorCode = 403).feedProblem(11 * day))
        assertNotNull(public.copy(feedErrorCode = 403).feedProblem(13 * day))
        assertNotNull(public.copy(feedErrorCode = 401).feedProblem(10 * day))
        assertNotNull(public.copy(feedErrorCode = FeedError.UNREACHABLE).feedProblem(13 * day))
    }
}
