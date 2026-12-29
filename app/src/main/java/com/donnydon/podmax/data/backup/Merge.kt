package com.donnydon.podmax.data.backup

import com.donnydon.podmax.data.KnownEpisodes
import com.donnydon.podmax.data.db.BookmarkEntity
import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.feed.ParsedEpisode

/**
 * An episode that's on the phone and in the backup. Nothing the listener did on the phone is lost:
 * the side that was played most recently has the right position, and stars add up.
 */
internal fun mergeEpisode(phone: EpisodeEntity, backup: EpisodeEntity): EpisodeEntity {
    val listened = when {
        // Marked as played by hand, or the history was cleared since.
        phone.played && phone.lastPlayedAt == 0L -> phone
        phone.lastPlayedAt != backup.lastPlayedAt -> if (backup.lastPlayedAt > phone.lastPlayedAt) backup else phone
        phone.played != backup.played -> if (backup.played) backup else phone
        else -> if (backup.positionMs > phone.positionMs) backup else phone
    }
    return phone.copy(
        played = listened.played,
        positionMs = listened.positionMs,
        // The length was measured by the player on the side that played it.
        durationMs = listened.durationMs.takeIf { it > 0 } ?: phone.durationMs,
        lastPlayedAt = maxOf(phone.lastPlayedAt, backup.lastPlayedAt),
        isNew = phone.isNew && !listened.played,
        starred = phone.starred || backup.starred,
    )
}

/** A podcast that's on the phone and in the backup. [withSettings] also takes over its settings. */
internal fun mergePodcast(phone: PodcastEntity, backup: PodcastEntity, withSettings: Boolean): PodcastEntity {
    val followed = phone.copy(
        subscribed = phone.subscribed || backup.subscribed,
        subscribedAt = if (phone.subscribed) phone.subscribedAt else backup.subscribedAt,
        username = phone.username ?: backup.username,
        password = if (phone.username != null) phone.password else backup.password,
    )
    // One that was only looked at on the phone has no settings of its own yet.
    if (!withSettings && phone.subscribed) return followed
    return followed.copy(
        playbackSpeed = backup.playbackSpeed,
        skipIntroSec = backup.skipIntroSec,
        skipOutroSec = backup.skipOutroSec,
        autoDownload = backup.autoDownload,
        notifyNewEpisodes = backup.notifyNewEpisodes,
        newestFirst = backup.newestFirst,
        keepDownloads = backup.keepDownloads,
        autoQueue = backup.autoQueue,
        privateFeed = backup.privateFeed ?: phone.privateFeed,
    )
}

/** Bookmarks from a backup that the phone doesn't have. One whose note was changed since is the same one. */
internal fun missingBookmarks(phone: List<BookmarkEntity>, backup: List<BookmarkEntity>): List<BookmarkEntity> {
    val known = phone.mapTo(HashSet()) { it.positionMs to it.createdAt }
    return backup.filter { known.add(it.positionMs to it.createdAt) }
}

/**
 * Pairs the episodes in a backup with those on the phone, by the same rules as a feed refresh.
 * With [otherAddress], the podcast has a different address on the phone (a renewed private link).
 */
internal fun matchEpisodes(
    phone: List<EpisodeEntity>,
    backup: List<BackupEpisode>,
    otherAddress: Boolean,
): List<Pair<BackupEpisode, EpisodeEntity?>> {
    val parsed = backup.associateWith { it.episode.asParsed() }
    val known = KnownEpisodes(phone, parsed.values.toList(), matchTitles = otherAddress)
    return backup.map { it to known.find(parsed.getValue(it)) }
}

private fun EpisodeEntity.asParsed() = ParsedEpisode(
    guid = guid,
    title = title,
    description = "",
    // Feeds without guids are known by the audio address they had at first; see KnownEpisodes.
    audioUrl = if (guid.substringBefore('?') == audioUrl.substringBefore('?')) guid else audioUrl,
    mimeType = null, fileSize = 0, durationMs = 0, pubDate = pubDate, imageUrl = null, link = null,
    chaptersUrl = null, season = null, episodeNumber = null, episodeType = null,
)
