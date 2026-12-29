package com.donnydon.podmax

import com.donnydon.podmax.data.feed.FeedParser
import com.donnydon.podmax.data.feed.RecommendedFeed
import com.donnydon.podmax.data.feed.Recommendations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendationsTest {
    private val feed = """
        <rss version="2.0" xmlns:podcast="https://podcastindex.org/namespace/1.0">
          <channel>
            <title>Show</title>
            <podcast:podroll>
              <podcast:remoteItem feedGuid="g1" feedUrl="https://one.com/rss"/>
              <podcast:remoteItem feedGuid="g2" feedUrl="https://two.com/rss" medium="podcast" title=" Two "/>
              <podcast:remoteItem feedGuid="g3"/>
              <podcast:remoteItem feedGuid="g4" feedUrl="https://music.com/rss" medium="music"/>
              <podcast:remoteItem feedGuid="g5" feedUrl="ftp://five.com/rss"/>
              <podcast:remoteItem feedGuid="g1" feedUrl="https://one.com/rss"/>
            </podcast:podroll>
            <item><title>1</title><guid>1</guid><enclosure url="https://a.com/1.mp3" type="audio/mpeg"/></item>
            <item><title>2</title><guid>2</guid><enclosure url="https://a.com/2.mp3" type="audio/mpeg"/></item>
            <item><title>3</title><guid>3</guid><enclosure url="https://a.com/3.mp3" type="audio/mpeg"/></item>
          </channel>
        </rss>
    """.trimIndent()

    @Test
    fun readsRecommendations() {
        val parsed = FeedParser().parse(feed.byteInputStream())
        assertEquals(
            listOf(RecommendedFeed("https://one.com/rss", null), RecommendedFeed("https://two.com/rss", "Two")),
            parsed.recommendations,
        )
        assertEquals(3, parsed.episodes.size)
    }

    @Test
    fun stopsEarlyWhenAsked() {
        // The rest isn't even valid XML, which shows it is never read.
        val broken = feed.substringBefore("<item><title>3") + "<item><<<"
        val parsed = FeedParser().parse(broken.byteInputStream(), maxItems = 2)
        assertEquals("Show", parsed.title)
        assertEquals(listOf("1", "2"), parsed.episodes.map { it.title })
        assertEquals(2, parsed.recommendations.size)
    }

    @Test
    fun survivesStorage() {
        val feeds = listOf(RecommendedFeed("https://one.com/rss?a=1&b=\"2\"", null), RecommendedFeed("https://two.com/rss", "Zwei „2“"))
        assertEquals(feeds, Recommendations.decode(Recommendations.encode(feeds)))
        assertNull(Recommendations.encode(emptyList()))
        assertTrue(Recommendations.decode(null).isEmpty())
        assertTrue(Recommendations.decode("garbage").isEmpty())
    }
}
