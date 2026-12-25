package com.donnydon.podmax

import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.feed.FeedParser
import com.donnydon.podmax.data.feed.Opml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class FeedParserTest {
    private fun parse(xml: String) = FeedParser().parse(xml.byteInputStream())

    private fun utc(s: String): Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s)!!.time

    @Test
    fun parsesTypicalItunesFeed() {
        val feed = parse(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
                 xmlns:content="http://purl.org/rss/1.0/modules/content/"
                 xmlns:podcast="https://podcastindex.org/namespace/1.0">
              <channel>
                <title>My Show</title>
                <link>https://example.com</link>
                <description>Short</description>
                <itunes:author>Jane Host</itunes:author>
                <itunes:image href="https://example.com/art.jpg"/>
                <image><url>https://example.com/small.jpg</url><title>Not the title</title></image>
                <item>
                  <title>Episode 2</title>
                  <guid isPermaLink="false">ep-2</guid>
                  <pubDate>Wed, 02 Oct 2002 13:00:00 GMT</pubDate>
                  <enclosure url="https://cdn.example.com/2.mp3" length="12345" type="audio/mpeg"/>
                  <itunes:duration>1:02:03</itunes:duration>
                  <description>Plain summary</description>
                  <content:encoded><![CDATA[<p>Long <b>notes</b> at 12:34</p>]]></content:encoded>
                  <itunes:season>3</itunes:season>
                  <itunes:episode>2</itunes:episode>
                  <itunes:episodeType>full</itunes:episodeType>
                  <itunes:image href="https://example.com/ep2.jpg"/>
                  <podcast:chapters url="https://example.com/2.json" type="application/json+chapters"/>
                  <podcast:transcript url="https://example.com/2.vtt" type="text/vtt"/>
                </item>
                <item>
                  <title>Blog post without audio</title>
                  <guid>post</guid>
                </item>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals("My Show", feed.title)
        assertEquals("Jane Host", feed.author)
        assertEquals("https://example.com/art.jpg", feed.artworkUrl)
        assertEquals(1, feed.episodes.size)
        val e = feed.episodes.single()
        assertEquals("ep-2", e.guid)
        assertEquals("https://cdn.example.com/2.mp3", e.audioUrl)
        assertEquals(12345L, e.fileSize)
        assertEquals(3_723_000L, e.durationMs)
        assertEquals(utc("2002-10-02 13:00:00"), e.pubDate)
        assertTrue(e.description.contains("<b>notes</b>"))
        assertEquals(3, e.season)
        assertEquals(2, e.episodeNumber)
        assertEquals("https://example.com/ep2.jpg", e.imageUrl)
        assertEquals("https://example.com/2.json", e.chaptersUrl)
    }

    @Test
    fun toleratesHtmlEntitiesAndDefaultNamespace() {
        val feed = parse(
            """
            <rss version="2.0" xmlns="http://backend.userland.com/rss2">
              <channel>
                <title>Caf&eacute; &amp; Talk&nbsp;Show</title>
                <item>
                  <title>One</title>
                  <enclosure url="http://example.com/1.m4a" type="audio/x-m4a"/>
                </item>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertTrue(feed.title.startsWith("Caf"))
        assertEquals("http://example.com/1.m4a", feed.episodes.single().audioUrl)
        // No guid: the audio URL identifies the episode.
        assertEquals("http://example.com/1.m4a", feed.episodes.single().guid)
    }

    @Test
    fun followsNewFeedUrlAndMediaContentFallback() {
        val feed = parse(
            """
            <rss xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>Moved</title>
                <itunes:new-feed-url>https://new.example.com/feed</itunes:new-feed-url>
                <item>
                  <title>Media only</title>
                  <media:content url="https://example.com/m.mp3" type="audio/mpeg"/>
                </item>
              </channel>
            </rss>
            """.trimIndent()
        )
        assertEquals("https://new.example.com/feed", feed.newFeedUrl)
        assertEquals("https://example.com/m.mp3", feed.episodes.single().audioUrl)
    }

    @Test
    fun parsesAtomEnclosures() {
        val feed = parse(
            """
            <feed xmlns="http://www.w3.org/2005/Atom">
              <title>Atom Cast</title>
              <entry>
                <title>A1</title>
                <id>urn:a1</id>
                <published>2024-05-01T10:00:00Z</published>
                <link rel="enclosure" href="https://example.com/a1.mp3" type="audio/mpeg" length="99"/>
              </entry>
            </feed>
            """.trimIndent()
        )
        assertEquals("Atom Cast", feed.title)
        val e = feed.episodes.single()
        assertEquals("urn:a1", e.guid)
        assertEquals(utc("2024-05-01 10:00:00"), e.pubDate)
    }

    @Test
    fun parsesDateVariants() {
        val p = FeedParser()
        val expected = utc("2002-10-02 13:00:00")
        assertEquals(expected, p.parseDate("Wed, 02 Oct 2002 13:00:00 GMT"))
        assertEquals(expected, p.parseDate("Wed, 2 Oct 2002 08:00:00 EST"))
        assertEquals(expected, p.parseDate("02 Oct 2002 15:00:00 +0200"))
        assertEquals(expected, p.parseDate("Wednesday, 02 October 2002 13:00:00 UT"))
        assertEquals(expected, p.parseDate("2002-10-02T08:00:00-05:00"))
        assertEquals(utc("2002-10-02 13:00:00"), p.parseDate("Thu, 02 Oct 2002 13:00 GMT"))
        assertEquals(0L, p.parseDate("not a date"))
    }

    @Test
    fun parsesDurationVariants() {
        val p = FeedParser()
        assertEquals(3_723_000L, p.parseDuration("1:02:03"))
        assertEquals(3_723_000L, p.parseDuration("62:03"))
        assertEquals(3_723_000L, p.parseDuration("3723"))
        assertEquals(3_723_500L, p.parseDuration("3723.5"))
        assertEquals(0L, p.parseDuration(""))
        assertEquals(0L, p.parseDuration("abc"))
    }

    @Test
    fun opmlRoundTrip() {
        val podcasts = listOf(
            PodcastEntity(feedUrl = "https://a.example.com/feed?x=1&y=2", title = "A & B"),
            PodcastEntity(feedUrl = "https://c.example.com/rss", title = "\"Quoted\""),
        )
        val out = ByteArrayOutputStream()
        Opml.write(podcasts, out)
        val back = Opml.read(out.toByteArray().inputStream())
        assertEquals(listOf("https://a.example.com/feed?x=1&y=2", "https://c.example.com/rss"), back.map { it.feedUrl })
        assertEquals("A & B", back.first().title)
    }

    @Test
    fun opmlReadsNestedOutlinesAndSkipsFolders() {
        val entries = Opml.read(
            """
            <opml version="1.0"><body>
              <outline text="Folder">
                <outline text="Show" type="rss" xmlUrl="https://x.example.com/feed"/>
              </outline>
              <outline text="Dup" xmlurl="https://x.example.com/feed"/>
            </body></opml>
            """.trimIndent().byteInputStream()
        )
        assertEquals(1, entries.size)
        assertEquals("Show", entries.single().title)
        assertNull(entries.firstOrNull { it.feedUrl.isBlank() })
    }
}
