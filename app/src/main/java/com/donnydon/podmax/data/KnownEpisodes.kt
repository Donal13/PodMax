package com.donnydon.podmax.data

import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.feed.ParsedEpisode
import com.donnydon.podmax.data.feed.ParsedFeed

/**
 * Finds the stored episode for one in a freshly fetched feed. Normally the guid settles it, with
 * two exceptions:
 *
 * Feeds without guids are identified by their audio address, and private hosts sign that anew each
 * time (…/12.mp3?token=…), so those are also matched on the address without its query. That only
 * counts when it's unambiguous: some hosts serve every episode from one path (play.php?id=12).
 *
 * With [matchTitles], for a podcast that was just given a new address, episodes also match by
 * title: a show's public and members-only feeds often number the same episodes differently.
 */
internal class KnownEpisodes(
    stored: List<EpisodeEntity>,
    fetched: List<ParsedEpisode>,
    matchTitles: Boolean = false,
) {
    private val byGuid = stored.associateBy { it.guid }
    private val byPath = stored.filter { it.guid.startsWith("http") }.uniqueBy { path(it.guid) }
    private val fetchedByPath = fetched.filter { it.hasNoGuid }.uniqueBy { path(it.guid) }

    private val byTitle: Map<String, EpisodeEntity>
    private val fetchedByTitle: Map<String, ParsedEpisode>

    init {
        if (matchTitles) {
            // Only episodes the guid leaves over on both sides.
            val fetchedGuids = fetched.uniqueBy { it.guid }
            byTitle = stored.filter { it.guid !in fetchedGuids }.uniqueBy { title(it.title) }
            fetchedByTitle = fetchedGuids.values.filter { it.guid !in byGuid }.uniqueBy { title(it.title) }
        } else {
            byTitle = emptyMap()
            fetchedByTitle = emptyMap()
        }
    }

    fun find(e: ParsedEpisode): EpisodeEntity? = byGuid[e.guid] ?: findByPath(e) ?: findByTitle(e)

    /** The guid to store for [e]: the new feed's if it only matched by title, so later refreshes match directly. */
    fun guidFor(e: ParsedEpisode, stored: EpisodeEntity): String =
        if (findByTitle(e)?.id == stored.id) e.guid else stored.guid

    private fun findByPath(e: ParsedEpisode): EpisodeEntity? {
        if (!e.hasNoGuid) return null
        val path = path(e.guid)
        return if (path in fetchedByPath) byPath[path] else null
    }

    private fun findByTitle(e: ParsedEpisode): EpisodeEntity? =
        if (fetchedByTitle[title(e.title)]?.guid == e.guid) byTitle[title(e.title)] else null

    private val ParsedEpisode.hasNoGuid get() = guid == audioUrl

    private fun path(url: String) = url.substringBefore('?')

    private fun title(title: String) = title.trim().lowercase()

    private fun <T> Collection<T>.uniqueBy(key: (T) -> String): Map<String, T> =
        groupBy(key).filterValues { it.size == 1 }.mapValues { it.value.single() }
}

/** Whether a feed plausibly belongs to a podcast that's already in the library. */
internal fun isSamePodcast(title: String, known: List<EpisodeEntity>, feed: ParsedFeed): Boolean {
    if (known.isEmpty() || feed.title.equals(title, ignoreCase = true)) return true
    val guids = known.mapTo(HashSet()) { it.guid }
    if (feed.episodes.any { it.guid in guids }) return true
    // One shared title isn't enough: plenty of shows have a "Trailer".
    val titles = known.mapTo(HashSet()) { it.title.trim().lowercase() }
    val needed = minOf(3, feed.episodes.size, known.size).coerceAtLeast(1)
    return feed.episodes.count { it.title.trim().lowercase() in titles } >= needed
}
