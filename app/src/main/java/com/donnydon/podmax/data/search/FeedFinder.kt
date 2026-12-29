package com.donnydon.podmax.data.search

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Finds podcast feeds from things that aren't feeds: Apple Podcasts links and ordinary websites. */
object FeedFinder {
    private val APPLE_ID = Regex("""/id(\d{4,})""")
    private val APPLE_LINK = Regex("""(?:podcasts|itunes)\.apple\.com/[^\s"'<>\\]*?/id(\d{4,})""", RegexOption.IGNORE_CASE)
    private val TAG = Regex("""<(link|a)\b((?:[^>"']|"[^"]*"|'[^']*')*)>""", RegexOption.IGNORE_CASE)
    private val ATTRIBUTE = Regex("""([a-zA-Z-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")
    private val FEED_PATHS = listOf(
        Regex("""/(?:feed|rss|podcast-feed)/?$""", RegexOption.IGNORE_CASE), // /show/feed
        Regex("""\.rss$|/(?:feed|rss|podcast|index|atom)\.xml$""", RegexOption.IGNORE_CASE), // /show.rss
        Regex("""^/(?:feeds?|rss)/[^/.]+/?$""", RegexOption.IGNORE_CASE), // /rss/show
    )
    private val FEED_HOST = Regex("""^(?:feeds?|rss)\.""")
    private val FEED_SCHEMES = listOf("feed:", "itpc:", "pcast:", "podcast:")

    /** The podcast id in a link to Apple Podcasts, or null if it's something else. */
    fun appleId(url: String): String? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        if (u.host != "podcasts.apple.com" && u.host != "itunes.apple.com") return null
        return APPLE_ID.find(u.encodedPath)?.groupValues?.get(1)
    }

    /** The country in a link to Apple Podcasts: a few podcasts are only listed in some countries. */
    fun appleCountry(url: String): String? =
        url.trim().toHttpUrlOrNull()?.pathSegments?.firstOrNull()?.lowercase()?.takeIf { it in Countries.all }

    /** What to do instead with a link to a site that never leads to a feed, or null for other links. */
    fun withoutFeed(url: String): String? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        fun on(host: String) = u.host == host || u.host.endsWith(".$host")
        return when {
            on("patreon.com") && u.pathSegments.first() != "rss" ->
                "That's a page on Patreon, not your private link. In the Patreon app, open the creator's page and tap " +
                    "More (…) → Add to podcast app to copy it. On the website it's under Membership → Listen in other podcast apps."
            on("open.spotify.com") || on("youtube.com") || on("youtu.be") ->
                "Spotify and YouTube don't share podcast feeds. Try searching for the show by name."
            else -> null
        }
    }

    /** Whether the start of a response is a web page rather than a feed. */
    fun isWebPage(start: String): Boolean {
        val s = start.lowercase()
        return (s.contains("<!doctype html") || s.contains("<html")) && !s.contains("<rss")
    }

    /** What a web page says about podcasts. */
    class Links(
        /** Feed addresses, the likeliest first. */
        val feeds: List<String>,
        /** Podcast ids from links to Apple Podcasts, in page order. */
        val appleIds: List<String>,
        /** How many of [feeds] lie below the page's own address, such as /show/feed on /show. */
        val ownFeeds: Int,
    )

    fun links(page: HttpUrl, html: String): Links {
        val announced = LinkedHashSet<String>()
        val linked = LinkedHashSet<String>()
        for (tag in TAG.findAll(html)) {
            val attributes = ATTRIBUTE.findAll(tag.groupValues[2]).associate { m ->
                m.groupValues[1].lowercase() to unescape(m.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty())
            }
            val href = attributes["href"]?.trim()?.ifBlank { null } ?: continue
            val title = attributes["title"].orEmpty()
            if (title.contains("comments", ignoreCase = true) || href.contains("/comments/", ignoreCase = true)) continue
            if (tag.groupValues[1].equals("link", ignoreCase = true)) {
                val type = attributes["type"].orEmpty().lowercase()
                val alternate = "alternate" in attributes["rel"].orEmpty().lowercase().split(' ')
                if (alternate && (type == "application/rss+xml" || type == "application/atom+xml")) {
                    resolve(page, href)?.let { announced += it }
                }
            } else {
                resolve(page, href)?.takeIf { looksLikeFeed(href, it) }?.let { linked += it }
            }
        }
        val all = (announced + linked).filter { it != page.toString() }
        val (own, others) = all.partition { isBelow(page, it) }
        return Links(
            feeds = (own + others).take(MAX_FEEDS),
            appleIds = APPLE_LINK.findAll(html).map { it.groupValues[1] }.distinct().take(MAX_FEEDS).toList(),
            ownFeeds = own.size.coerceAtMost(MAX_FEEDS),
        )
    }

    private fun resolve(page: HttpUrl, href: String): String? {
        val scheme = FEED_SCHEMES.firstOrNull { href.startsWith(it, ignoreCase = true) }
        val address = if (scheme == null) href else {
            val rest = href.substring(scheme.length).removePrefix("//")
            if (rest.startsWith("http", ignoreCase = true)) rest else "https://$rest"
        }
        return page.resolve(address)?.newBuilder()?.fragment(null)?.build()?.toString()
    }

    private fun looksLikeFeed(href: String, url: String): Boolean {
        if (FEED_SCHEMES.any { href.startsWith(it, ignoreCase = true) }) return true
        val u = url.toHttpUrlOrNull() ?: return false
        return FEED_HOST.containsMatchIn(u.host) || FEED_PATHS.any { it.containsMatchIn(u.encodedPath) }
    }

    /** /shows/one/feed or /shows/one.rss, seen from /shows/one. Meaningless for a home page. */
    private fun isBelow(page: HttpUrl, url: String): Boolean {
        val u = url.toHttpUrlOrNull() ?: return false
        val path = page.encodedPath.trimEnd('/')
        if (path.isEmpty() || u.host.removePrefix("www.") != page.host.removePrefix("www.")) return false
        return u.encodedPath.startsWith("$path/") || u.encodedPath.startsWith("$path.")
    }

    private fun unescape(s: String) = s.replace("&#38;", "&").replace("&#x26;", "&", ignoreCase = true).replace("&amp;", "&")

    private const val MAX_FEEDS = 8
}
