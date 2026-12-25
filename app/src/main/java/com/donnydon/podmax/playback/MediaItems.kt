package com.donnydon.podmax.playback

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.net.TrackingPrefixes
import java.io.File

object MediaIds {
    const val ROOT = "root"
    const val QUEUE = "queue"
    const val LATEST = "latest"
    const val IN_PROGRESS = "in_progress"
    const val DOWNLOADS = "downloads"
    const val PODCASTS = "podcasts"
    private const val EPISODE_PREFIX = "episode:"
    private const val PODCAST_PREFIX = "podcast:"

    fun episode(id: Long) = "$EPISODE_PREFIX$id"
    fun podcast(id: Long) = "$PODCAST_PREFIX$id"

    fun episodeId(mediaId: String?): Long? =
        mediaId?.takeIf { it.startsWith(EPISODE_PREFIX) }?.removePrefix(EPISODE_PREFIX)?.toLongOrNull()

    fun podcastId(mediaId: String?): Long? =
        mediaId?.takeIf { it.startsWith(PODCAST_PREFIX) }?.removePrefix(PODCAST_PREFIX)?.toLongOrNull()
}

/**
 * A playable item for the player, preferring the downloaded copy when there is one. With
 * [skipTracking], streams go straight to the audio file instead of through measurement redirects.
 */
fun EpisodeItem.toMediaItem(localFile: File?, skipTracking: Boolean = true): MediaItem {
    val e = episode
    val remote = if (skipTracking) TrackingPrefixes.strip(e.audioUrl) else e.audioUrl
    val uri = localFile?.let { Uri.fromFile(it) } ?: Uri.parse(remote)
    return MediaItem.Builder()
        .setMediaId(MediaIds.episode(e.id))
        .setUri(uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(e.title)
                .setArtist(podcastTitle)
                .setAlbumTitle(podcastTitle)
                .setDisplayTitle(e.title)
                .setSubtitle(podcastTitle)
                .setArtworkUri(artwork?.let { Uri.parse(it) })
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE)
                .apply { if (e.durationMs > 0) setDurationMs(e.durationMs) }
                .build()
        )
        .build()
}

fun browsableItem(
    id: String,
    title: String,
    artwork: String? = null,
    subtitle: String? = null,
    mediaType: Int = MediaMetadata.MEDIA_TYPE_FOLDER_PODCASTS,
): MediaItem =
    MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setArtworkUri(artwork?.let { Uri.parse(it) })
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(mediaType)
                .build()
        )
        .build()

fun PodcastEntity.toBrowsableItem(): MediaItem =
    browsableItem(MediaIds.podcast(id), title, artworkUrl, author, MediaMetadata.MEDIA_TYPE_PODCAST)
