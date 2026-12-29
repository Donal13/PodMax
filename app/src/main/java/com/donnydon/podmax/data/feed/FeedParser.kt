package com.donnydon.podmax.data.feed

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class ParsedFeed(
    val title: String,
    val author: String,
    val description: String,
    val artworkUrl: String?,
    val link: String?,
    val newFeedUrl: String?,
    val episodes: List<ParsedEpisode>,
    /** The feed asks not to be listed in directories (itunes:block), as members-only feeds do. */
    val unlisted: Boolean = false,
    /** Podcasts this one recommends to its listeners. */
    val recommendations: List<RecommendedFeed> = emptyList(),
)

data class ParsedEpisode(
    val guid: String,
    val title: String,
    val description: String,
    val audioUrl: String,
    val mimeType: String?,
    val fileSize: Long,
    val durationMs: Long,
    val pubDate: Long,
    val imageUrl: String?,
    val link: String?,
    val chaptersUrl: String?,
    val season: Int?,
    val episodeNumber: Int?,
    val episodeType: String?,
)

open class FeedParseException(message: String) : Exception(message)

/**
 * Parses RSS 2.0 podcast feeds, including the iTunes and Podcasting 2.0 namespaces, and
 * (minimally) Atom feeds with enclosure links. Transcript tags are deliberately ignored.
 */
class FeedParser {
    private companion object {
        const val MAX_RECOMMENDATIONS = 30
    }

    private object Ns {
        const val ITUNES = "http://www.itunes.com/dtds/podcast-1.0.dtd"
        const val CONTENT = "http://purl.org/rss/1.0/modules/content/"
        const val MEDIA = "http://search.yahoo.com/mrss/"
        const val ATOM = "http://www.w3.org/2005/Atom"
        const val DC = "http://purl.org/dc/elements/1.1/"
        fun isPodcastIndex(ns: String?) = ns != null && ns.contains("podcastindex", ignoreCase = true)
    }

    private val dateFormats = listOf(
        "d MMM yyyy HH:mm:ss Z",
        "d MMM yyyy HH:mm:ss z",
        "d MMM yyyy HH:mm Z",
        "d MMM yyyy HH:mm z",
        "d MMM yyyy HH:mm:ss",
        "d MMM yy HH:mm:ss Z",
        "d MMM yy HH:mm:ss z",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
        "d MMM yyyy",
        "yyyy-MM-dd",
    ).map { pattern ->
        SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }

    /** Namespace of the RSS elements themselves: normally none, rarely a default namespace. */
    private var rssNs = ""

    private fun isRss(ns: String?) = ns.isNullOrEmpty() || ns == rssNs

    private var maxItems = Int.MAX_VALUE

    /** Parses a feed. With [maxItems], stops after that many items and leaves the rest unread. */
    fun parse(input: InputStream, maxItems: Int = Int.MAX_VALUE): ParsedFeed {
        this.maxItems = maxItems
        val p = XmlPullParserFactory.newInstance().newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        runCatching { p.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        p.setInput(input, null)
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                when {
                    p.name == "channel" -> {
                        rssNs = p.namespace.orEmpty()
                        return parseChannel(p)
                    }
                    p.name == "feed" && p.namespace == Ns.ATOM -> return parseAtom(p)
                }
            }
            event = p.next()
        }
        throw FeedParseException("This doesn't look like a podcast feed")
    }

    private fun parseChannel(p: XmlPullParser): ParsedFeed {
        var title = ""
        var author = ""
        var owner = ""
        var description = ""
        var summary = ""
        var itunesImage: String? = null
        var rssImage: String? = null
        var link: String? = null
        var newFeedUrl: String? = null
        var unlisted = false
        var recommendations = emptyList<RecommendedFeed>()
        var items = 0
        val episodes = ArrayList<ParsedEpisode>()
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && p.depth == depth) break
            if (e != XmlPullParser.START_TAG || p.depth != depth + 1) continue
            val ns = p.namespace
            when {
                isRss(ns) && p.name == "title" -> title = p.readText()
                isRss(ns) && p.name == "link" -> link = p.readText().ifBlank { null }
                isRss(ns) && p.name == "description" -> description = p.readText()
                isRss(ns) && p.name == "image" -> rssImage = parseRssImage(p)
                isRss(ns) && p.name == "item" -> {
                    parseItem(p)?.let { episodes += it }
                    if (++items >= maxItems) break
                }
                ns == Ns.ITUNES && p.name == "author" -> author = p.readText()
                ns == Ns.ITUNES && p.name == "summary" -> summary = p.readText()
                ns == Ns.ITUNES && p.name == "image" -> {
                    itunesImage = p.attr("href")
                    p.skip()
                }
                ns == Ns.ITUNES && p.name == "owner" -> owner = parseOwnerName(p)
                ns == Ns.ITUNES && p.name == "new-feed-url" -> newFeedUrl = p.readText().ifBlank { null }
                Ns.isPodcastIndex(ns) && p.name == "podroll" -> recommendations = parsePodroll(p)
                ns == Ns.ITUNES && p.name == "block" -> unlisted = p.readText().equals("yes", ignoreCase = true)
                else -> p.skip()
            }
        }
        if (title.isBlank() && episodes.isEmpty()) throw FeedParseException("The feed is empty")
        return ParsedFeed(
            title = title.ifBlank { "Untitled podcast" },
            author = author.ifBlank { owner },
            description = description.ifBlank { summary },
            artworkUrl = itunesImage ?: rssImage,
            link = link,
            newFeedUrl = newFeedUrl,
            episodes = episodes,
            unlisted = unlisted,
            recommendations = recommendations,
        )
    }

    private fun parsePodroll(p: XmlPullParser): List<RecommendedFeed> {
        val out = ArrayList<RecommendedFeed>()
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && p.depth == depth) break
            if (e != XmlPullParser.START_TAG) continue
            if (p.name == "remoteItem") {
                // Without an address only a guid is left, which takes a third-party index to look up.
                val url = p.attr("feedUrl")?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                val medium = p.attr("medium")
                if (url != null && (medium == null || medium == "podcast")) {
                    out += RecommendedFeed(url, p.attr("title")?.trim()?.ifBlank { null })
                }
            }
            p.skip()
        }
        return out.distinctBy { it.feedUrl }.take(MAX_RECOMMENDATIONS)
    }

    private fun parseRssImage(p: XmlPullParser): String? {
        var url: String? = null
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && p.depth == depth) break
            if (e == XmlPullParser.START_TAG) {
                if (p.name == "url") url = p.readText().ifBlank { null } else p.skip()
            }
        }
        return url
    }

    private fun parseOwnerName(p: XmlPullParser): String {
        var name = ""
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && p.depth == depth) break
            if (e == XmlPullParser.START_TAG) {
                if (p.name == "name") name = p.readText() else p.skip()
            }
        }
        return name
    }

    private fun parseItem(p: XmlPullParser): ParsedEpisode? {
        var title = ""
        var guid: String? = null
        var pubDate = 0L
        var enclosureUrl: String? = null
        var enclosureType: String? = null
        var enclosureLength = 0L
        var mediaUrl: String? = null
        var mediaType: String? = null
        var duration = 0L
        var description = ""
        var contentEncoded = ""
        var summary = ""
        var image: String? = null
        var link: String? = null
        var chapters: String? = null
        var season: Int? = null
        var episodeNumber: Int? = null
        var episodeType: String? = null
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && p.depth == depth) break
            if (e != XmlPullParser.START_TAG || p.depth != depth + 1) continue
            val ns = p.namespace
            when {
                isRss(ns) && p.name == "title" -> title = p.readText()
                isRss(ns) && p.name == "guid" -> guid = p.readText().ifBlank { null }
                isRss(ns) && p.name == "pubDate" -> pubDate = parseDate(p.readText())
                ns == Ns.DC && p.name == "date" -> if (pubDate == 0L) pubDate = parseDate(p.readText()) else p.skip()
                isRss(ns) && p.name == "link" -> link = p.readText().ifBlank { null }
                isRss(ns) && p.name == "description" -> description = p.readText()
                isRss(ns) && p.name == "enclosure" -> {
                    val url = p.attr("url")
                    val type = p.attr("type")
                    val isMedia = type == null || type.startsWith("audio") || type.startsWith("video") ||
                        type == "application/octet-stream"
                    if (enclosureUrl == null && !url.isNullOrBlank() && isMedia) {
                        enclosureUrl = url.trim()
                        enclosureType = type
                        enclosureLength = p.attr("length")?.trim()?.toLongOrNull() ?: 0L
                    }
                    p.skip()
                }
                ns == Ns.MEDIA && p.name == "content" -> {
                    if (mediaUrl == null) {
                        val type = p.attr("type")
                        if (type == null || type.startsWith("audio") || type.startsWith("video")) {
                            mediaUrl = p.attr("url")
                            mediaType = type
                        }
                    }
                    p.skip()
                }
                ns == Ns.CONTENT && p.name == "encoded" -> contentEncoded = p.readText()
                ns == Ns.ITUNES && p.name == "summary" -> summary = p.readText()
                ns == Ns.ITUNES && p.name == "duration" -> duration = parseDuration(p.readText())
                ns == Ns.ITUNES && p.name == "image" -> {
                    image = p.attr("href")
                    p.skip()
                }
                ns == Ns.ITUNES && p.name == "season" -> season = p.readText().toIntOrNull()
                ns == Ns.ITUNES && p.name == "episode" -> episodeNumber = p.readText().toIntOrNull()
                ns == Ns.ITUNES && p.name == "episodeType" -> episodeType = p.readText().lowercase().ifBlank { null }
                ns == Ns.ITUNES && p.name == "title" -> if (title.isBlank()) title = p.readText() else p.skip()
                Ns.isPodcastIndex(ns) && p.name == "chapters" -> {
                    chapters = p.attr("url")
                    p.skip()
                }
                else -> p.skip()
            }
        }
        val audio = enclosureUrl ?: mediaUrl ?: return null
        val notes = listOf(contentEncoded, description, summary).maxByOrNull { it.length }.orEmpty()
        return ParsedEpisode(
            guid = guid ?: audio,
            title = title.ifBlank { "Untitled episode" },
            description = notes,
            audioUrl = audio,
            mimeType = enclosureType ?: mediaType,
            fileSize = enclosureLength,
            durationMs = duration,
            pubDate = pubDate,
            imageUrl = image?.ifBlank { null },
            link = link,
            chaptersUrl = chapters?.ifBlank { null },
            season = season,
            episodeNumber = episodeNumber,
            episodeType = episodeType,
        )
    }

    private fun parseAtom(p: XmlPullParser): ParsedFeed {
        var title = ""
        var author = ""
        var subtitle = ""
        var icon: String? = null
        var link: String? = null
        var items = 0
        val episodes = ArrayList<ParsedEpisode>()
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && p.depth == depth) break
            if (e != XmlPullParser.START_TAG || p.depth != depth + 1) continue
            when (p.name) {
                "title" -> title = p.readText()
                "subtitle" -> subtitle = p.readText()
                "icon", "logo" -> icon = p.readText().ifBlank { null }
                "author" -> author = parseOwnerName(p)
                "link" -> {
                    if (p.attr("rel") == null || p.attr("rel") == "alternate") link = p.attr("href")
                    p.skip()
                }
                "entry" -> {
                    parseAtomEntry(p)?.let { episodes += it }
                    if (++items >= maxItems) break
                }
                else -> p.skip()
            }
        }
        return ParsedFeed(title.ifBlank { "Untitled podcast" }, author, subtitle, icon, link, null, episodes)
    }

    private fun parseAtomEntry(p: XmlPullParser): ParsedEpisode? {
        var title = ""
        var id: String? = null
        var date = 0L
        var audio: String? = null
        var type: String? = null
        var length = 0L
        var content = ""
        var link: String? = null
        val depth = p.depth
        while (true) {
            val e = p.next()
            if (e == XmlPullParser.END_DOCUMENT) break
            if (e == XmlPullParser.END_TAG && p.depth == depth) break
            if (e != XmlPullParser.START_TAG || p.depth != depth + 1) continue
            when (p.name) {
                "title" -> title = p.readText()
                "id" -> id = p.readText()
                "published" -> date = parseDate(p.readText())
                "updated" -> if (date == 0L) date = parseDate(p.readText()) else p.skip()
                "content", "summary" -> content = p.readText().takeIf { it.length > content.length } ?: content
                "link" -> {
                    if (p.attr("rel") == "enclosure" && audio == null) {
                        audio = p.attr("href")
                        type = p.attr("type")
                        length = p.attr("length")?.toLongOrNull() ?: 0
                    } else if (p.attr("rel") == null || p.attr("rel") == "alternate") {
                        link = p.attr("href")
                    }
                    p.skip()
                }
                else -> p.skip()
            }
        }
        val url = audio ?: return null
        return ParsedEpisode(
            id ?: url, title.ifBlank { "Untitled episode" }, content, url, type, length, 0, date,
            null, link, null, null, null, null,
        )
    }

    fun parseDate(raw: String): Long {
        var s = raw.trim().replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return 0
        // Weekday names are often wrong or localized; drop them.
        s = s.replace(Regex("^[A-Za-z]+,?\\s+(?=\\d)"), "")
        s = s.replace(Regex("\\bUT\\b"), "GMT").replace(Regex("\\bZ$"), "+0000")
        for (format in dateFormats) {
            val pos = ParsePosition(0)
            val date = runCatching { format.parse(s, pos) }.getOrNull()
            if (date != null && pos.index > 0) return date.time
        }
        return 0
    }

    fun parseDuration(raw: String): Long {
        val s = raw.trim()
        if (s.isEmpty()) return 0
        val parts = s.split(":")
        return try {
            when (parts.size) {
                1 -> (s.toDouble() * 1000).toLong()
                2 -> (parts[0].toLong() * 60 + parts[1].toDouble()).times(1000).toLong()
                3 -> (parts[0].toLong() * 3600 + parts[1].toLong() * 60 + parts[2].toDouble()).times(1000).toLong()
                else -> 0
            }
        } catch (_: NumberFormatException) {
            0
        }
    }
}

private fun XmlPullParser.attr(name: String): String? =
    getAttributeValue(null, name) ?: getAttributeValue("", name)

/** Reads the text content of the current element, tolerating (and flattening) nested tags. */
internal fun XmlPullParser.readText(): String {
    val sb = StringBuilder()
    var depth = 1
    while (depth > 0) {
        when (next()) {
            XmlPullParser.TEXT -> sb.append(text)
            XmlPullParser.START_TAG -> {
                depth++
                // Keep inline XHTML readable as HTML.
                sb.append('<').append(name).append('>')
            }
            XmlPullParser.END_TAG -> {
                depth--
                if (depth > 0) sb.append("</").append(name).append('>')
            }
            XmlPullParser.END_DOCUMENT -> return sb.toString().trim()
        }
    }
    return sb.toString().trim()
}

internal fun XmlPullParser.skip() {
    if (eventType != XmlPullParser.START_TAG) return
    var depth = 1
    while (depth > 0) {
        when (next()) {
            XmlPullParser.START_TAG -> depth++
            XmlPullParser.END_TAG -> depth--
            XmlPullParser.END_DOCUMENT -> return
        }
    }
}
