package com.donnydon.podmax.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.donnydon.podmax.data.net.FeedLogin
import com.donnydon.podmax.data.net.PrivateFeeds

@Entity(
    tableName = "podcasts",
    indices = [Index(value = ["feedUrl"], unique = true)],
)
data class PodcastEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val feedUrl: String,
    val title: String,
    val author: String = "",
    val description: String = "",
    val artworkUrl: String? = null,
    val link: String? = null,
    val subscribed: Boolean = false,
    val subscribedAt: Long = 0,
    val lastRefreshAt: Long = 0,
    /** Publish date of the newest episode, used to sort the library by "recently updated". */
    val latestEpisodeAt: Long = 0,
    val etag: String? = null,
    val lastModified: String? = null,
    /** Null means "use the global default speed". */
    val playbackSpeed: Float? = null,
    val skipIntroSec: Int = 0,
    val skipOutroSec: Int = 0,
    val autoDownload: Boolean = false,
    val notifyNewEpisodes: Boolean = true,
    val newestFirst: Boolean = true,
    /** Set by the listener or the feed itself; null means "judge by the address" (see [isPrivate]). */
    val privateFeed: Boolean? = null,
    /** Sign-in for feeds behind HTTP Basic authentication. */
    val username: String? = null,
    val password: String? = null,
    /** Why the last refresh failed: an HTTP status or one of [FeedError]; [FeedError.NONE] when it worked. */
    @ColumnInfo(defaultValue = "0") val feedErrorCode: Int = FeedError.NONE,
    /** When refreshing started to fail, or 0. */
    @ColumnInfo(defaultValue = "0") val feedErrorSince: Long = 0,
    /** How many automatic downloads to keep: null uses the default from settings, 0 keeps all. */
    val keepDownloads: Int? = null,
    /** Podcasts this one recommends, as stored by Recommendations. */
    val recommendations: String? = null,
    /** Whether new episodes go into Up Next by themselves, one of [AutoQueue]. */
    @ColumnInfo(defaultValue = "0") val autoQueue: Int = AutoQueue.OFF,
)

object AutoQueue {
    const val OFF = 0
    const val AT_END = 1
    const val AT_TOP = 2
}

object FeedError {
    const val NONE = 0
    const val UNREADABLE = -1
    const val UNREACHABLE = -2
}

/** True when the feed's address is personal to the listener and must not be passed on. */
val PodcastEntity.isPrivate: Boolean
    get() = privateFeed ?: (username != null || PrivateFeeds.looksPrivate(feedUrl))

val PodcastEntity.login: FeedLogin?
    get() = username?.let { FeedLogin(it, password.orEmpty()) }

object DownloadState {
    const val NONE = 0
    const val QUEUED = 1
    const val DOWNLOADING = 2
    const val DONE = 3
    const val FAILED = 4
}

@Entity(
    tableName = "episodes",
    foreignKeys = [
        ForeignKey(
            entity = PodcastEntity::class,
            parentColumns = ["id"],
            childColumns = ["podcastId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["podcastId", "guid"], unique = true),
        Index(value = ["pubDate"]),
        Index(value = ["lastPlayedAt"]),
        Index(value = ["downloadState"]),
    ],
)
data class EpisodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val podcastId: Long,
    val guid: String,
    val title: String,
    /** Show notes, usually HTML. */
    val description: String = "",
    val audioUrl: String,
    val mimeType: String? = null,
    val fileSize: Long = 0,
    val durationMs: Long = 0,
    val pubDate: Long = 0,
    val imageUrl: String? = null,
    val link: String? = null,
    val chaptersUrl: String? = null,
    val season: Int? = null,
    val episodeNumber: Int? = null,
    val episodeType: String? = null,
    // Listening state
    val played: Boolean = false,
    val positionMs: Long = 0,
    val lastPlayedAt: Long = 0,
    val isNew: Boolean = false,
    val starred: Boolean = false,
    // Offline copy
    val downloadState: Int = DownloadState.NONE,
    val downloadedBytes: Long = 0,
    val downloadPath: String? = null,
    val addedAt: Long = 0,
    /** Downloaded by PodMax rather than by hand. Only these are ever removed to stay within limits. */
    @ColumnInfo(defaultValue = "0") val autoDownloaded: Boolean = false,
    @ColumnInfo(defaultValue = "0") val downloadedAt: Long = 0,
)

@Entity(
    tableName = "queue",
    foreignKeys = [
        ForeignKey(
            entity = EpisodeEntity::class,
            parentColumns = ["id"],
            childColumns = ["episodeId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class QueueEntity(
    @PrimaryKey val episodeId: Long,
    val position: Int = 0,
    /** Added by PodMax for a podcast with [PodcastEntity.autoQueue], not by hand. */
    @ColumnInfo(defaultValue = "0") val automatic: Boolean = false,
)

/** A podcast's place in a folder. It can be in several; a folder exists as long as something is in it. */
@Entity(
    tableName = "folders",
    primaryKeys = ["name", "podcastId"],
    foreignKeys = [
        ForeignKey(
            entity = PodcastEntity::class,
            parentColumns = ["id"],
            childColumns = ["podcastId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["podcastId"])],
)
data class FolderEntity(val name: String, val podcastId: Long)

/** A moment in an episode the listener wants to find again. */
@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = EpisodeEntity::class,
            parentColumns = ["id"],
            childColumns = ["episodeId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["episodeId"])],
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val episodeId: Long,
    val positionMs: Long,
    val note: String = "",
    val createdAt: Long = 0,
)

/** A bookmark with what a list of all bookmarks shows. */
data class BookmarkItem(
    @Embedded val bookmark: BookmarkEntity,
    val episodeTitle: String,
    val podcastTitle: String,
    val artwork: String?,
)

/** An episode joined with what the UI needs from its podcast. */
data class EpisodeItem(
    @Embedded val episode: EpisodeEntity,
    val podcastTitle: String,
    val podcastArtwork: String?,
    val inQueue: Boolean,
) {
    val id: Long get() = episode.id
    val artwork: String? get() = episode.imageUrl ?: podcastArtwork
    val isDownloaded: Boolean get() = episode.downloadState == DownloadState.DONE && episode.downloadPath != null
    val isInProgress: Boolean get() = !episode.played && episode.positionMs > 0
}

data class PodcastWithCounts(
    @Embedded val podcast: PodcastEntity,
    @ColumnInfo(name = "newCount") val newCount: Int,
    @ColumnInfo(name = "episodeCount") val episodeCount: Int,
)

/** A download as automatic clean-up sees it. */
data class StoredDownload(
    val id: Long,
    val podcastId: Long,
    val pubDate: Long,
    val played: Boolean,
    val bytes: Long,
    /** Downloaded by PodMax rather than by hand. */
    val automatic: Boolean,
    /** The file is complete (otherwise it's waiting or in progress). */
    val done: Boolean,
    /** Starred, started, playing or put in Up Next by hand: never removed automatically. */
    val protected: Boolean,
    /** The podcast's own limit; null means the default. */
    val keepDownloads: Int?,
)
