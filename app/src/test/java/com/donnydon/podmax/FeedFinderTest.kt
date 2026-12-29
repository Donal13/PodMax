package com.donnydon.podmax

import com.donnydon.podmax.data.search.FeedFinder
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedFinderTest {
    private fun links(page: String, html: String) = FeedFinder.links(page.toHttpUrl(), html)

    @Test
    fun readsAppleLinks() {
        val link = "https://podcasts.apple.com/gb/podcast/some-show/id1549883019?i=1000650"
        assertEquals("1549883019", FeedFinder.appleId(link))
        assertEquals("gb", FeedFinder.appleCountry(link))
        val bare = "https://podcasts.apple.com/podcast/id394775318"
        assertEquals("394775318", FeedFinder.appleId(bare))
        assertNull(FeedFinder.appleCountry(bare))
        assertNull(FeedFinder.appleId("https://example.com/podcast/id394775318"))
        assertNull(FeedFinder.appleId("https://podcasts.apple.com/us/browse"))
        assertNull(FeedFinder.appleId("not a link"))
    }

    @Test
    fun knowsSitesWithoutFeeds() {
        assertTrue(FeedFinder.withoutFeed("https://www.patreon.com/someshow")!!.contains("private link"))
        assertNull(FeedFinder.withoutFeed("https://www.patreon.com/rss/someshow?auth=abc"))
        assertTrue(FeedFinder.withoutFeed("https://open.spotify.com/show/abc")!!.contains("Spotify"))
        assertTrue(FeedFinder.withoutFeed("https://youtu.be/abc")!!.contains("YouTube"))
        assertNull(FeedFinder.withoutFeed("https://notpatreon.com/someshow"))
        assertNull(FeedFinder.withoutFeed("https://anchor.fm/s/1/podcast/rss"))
    }

    @Test
    fun tellsPagesFromFeeds() {
        assertTrue(FeedFinder.isWebPage("\n<!DOCTYPE html>\n<html lang=\"en\"><head>"))
        assertTrue(FeedFinder.isWebPage("<HTML><body>"))
        assertFalse(FeedFinder.isWebPage("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel>"))
        assertFalse(FeedFinder.isWebPage("<rss><channel><description><![CDATA[<html>hi</html>]]></description>"))
        assertFalse(FeedFinder.isWebPage("<?xml version=\"1.0\"?><feed xmlns=\"http://www.w3.org/2005/Atom\">"))
    }

    @Test
    fun findsAnnouncedFeeds() {
        val found = links(
            "https://example.com/",
            """
            <link rel="stylesheet" href="/style.css">
            <link href='/feed/podcast?a=1&amp;b=2' type='application/rss+xml' title='The Show' rel='alternate'>
            <link rel="alternate" type="application/rss+xml" title="The Show &raquo; Comments Feed" href="/comments/feed/">
            <link rel="alternate" type="application/json+oembed" href="/oembed">
            <link rel="alternate" hreflang="de" href="https://example.com/de/">
            """,
        )
        assertEquals(listOf("https://example.com/feed/podcast?a=1&b=2"), found.feeds)
        assertEquals(0, found.ownFeeds)
    }

    @Test
    fun findsLinkedFeeds() {
        val found = links(
            "https://www.example.com/listen",
            """
            <a href="/about">About</a> <a href="/feedback">Feedback</a> <a class=x href=https://feeds.host.com/show>RSS</a>
            <a href="podcast://cdn.example.net/pod.xml">Subscribe</a> <a href="show.rss#top">Feed</a>
            """,
        )
        assertEquals(
            listOf("https://feeds.host.com/show", "https://cdn.example.net/pod.xml", "https://www.example.com/show.rss"),
            found.feeds,
        )
    }

    @Test
    fun knowsHowHostsWriteFeedAddresses() {
        val feeds = listOf(
            "https://access.acast.com/rss/11c1773b-6d50-4dbb-b543-483046bdc241",
            "https://pinecast.com/feed/some-show",
            "https://anchor.fm/s/1a2b3c/podcast/rss",
            "https://www.spreaker.com/show/123/episodes/feed",
            "https://audioboom.com/channels/123.rss",
            "https://media.rss.com/some-show/feed.xml",
            "https://feed.example.com/some-show",
        )
        val others = listOf(
            "https://example.com/feedback", "https://example.com/rss/help.html", "https://example.com/news",
            "https://example.com/blog/rss-explained", "https://feedly.com/i/subscription",
        )
        for (url in feeds) assertEquals(listOf(url), links("https://example.com/", "<a href=\"$url\">x</a>").feeds)
        for (url in others) assertEquals(url, emptyList<String>(), links("https://example.com/", "<a href='$url'>x</a>").feeds)
    }

    @Test
    fun prefersTheFeedBelowThePage() {
        val html = """
            <link rel="alternate" type="application/rss+xml" title="Everything" href="https://example.fm/master/feed">
            <a href="https://www.example.fm/connected/feed">RSS</a>
        """
        val found = links("https://www.example.fm/connected", html)
        assertEquals("https://www.example.fm/connected/feed", found.feeds.first())
        assertEquals(1, found.ownFeeds)
        assertEquals(0, links("https://www.example.fm/", html).ownFeeds)
    }

    @Test
    fun findsAppleIdsOnPages() {
        val found = links(
            "https://example.org/",
            """
            <a href="https://podcasts.apple.com/us/podcast/one/id111111">Apple</a>
            <script>{"apple":"https://itunes.apple.com/podcast/two/id222222?mt=2"}</script>
            <a href="https://podcasts.apple.com/us/podcast/one/id111111">Again</a>
            """,
        )
        assertEquals(listOf("111111", "222222"), found.appleIds)
        assertTrue(found.feeds.isEmpty())
    }
}
