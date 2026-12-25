package com.donnydon.podmax.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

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
)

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
    val position: Int,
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
