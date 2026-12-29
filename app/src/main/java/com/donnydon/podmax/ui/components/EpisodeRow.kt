package com.donnydon.podmax.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.donnydon.podmax.data.db.DownloadState
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.playback.PlayerUiState
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions

/**
 * An episode in a list. While the listener is picking several rows, [selected] says whether this
 * one is picked; it's null otherwise. [note] is added to the line above the title.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EpisodeRow(
    item: EpisodeItem,
    player: PlayerUiState,
    showPodcast: Boolean,
    modifier: Modifier = Modifier,
    note: String? = null,
    selected: Boolean? = null,
    onSelect: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val actions = LocalActions.current
    val e = item.episode
    val isCurrent = player.episodeId == e.id
    val isPlaying = isCurrent && player.playWhenReady
    val position = if (isCurrent) player.positionMs else e.positionMs
    val duration = if (isCurrent && player.durationMs > 0) player.durationMs else e.durationMs
    val dim = if (e.played && !isCurrent) 0.6f else 1f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(if (selected == true) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .combinedClickable(
                onClick = { if (selected != null) onSelect?.invoke() else actions.open(e.id) },
                onLongClickLabel = onSelect?.let { "Select" },
                onLongClick = onSelect,
            )
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (selected != null) {
            Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                Checkbox(checked = selected, onCheckedChange = null)
            }
        } else {
            PodcastArt(item.artwork, 56.dp, Modifier.alpha(dim))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).alpha(dim)) {
            val meta = buildList {
                if (showPodcast) add(item.podcastTitle)
                add(Format.date(e.pubDate))
                if (e.season != null && e.episodeNumber != null) add("S${e.season} E${e.episodeNumber}")
                else if (e.episodeNumber != null) add("Ep. ${e.episodeNumber}")
                if (e.episodeType == "trailer") add("Trailer")
                if (e.episodeType == "bonus") add("Bonus")
                if (note != null) add(note)
            }.filter { it.isNotBlank() }.joinToString(" · ")
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.starred) {
                    Icon(Icons.Filled.Star, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.tertiary)
                    Spacer(Modifier.width(4.dp))
                }
                if (e.isNew && !e.played) {
                    CircleDot()
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    meta,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                e.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            if (selected == null) Row(verticalAlignment = Alignment.CenterVertically) {
                PlayPill(
                    isPlaying = isPlaying,
                    isBuffering = isCurrent && player.isBuffering,
                    label = when {
                        e.played && !isCurrent -> "Played"
                        position > 0 && duration > 0 -> Format.short(duration - position) + " left"
                        duration > 0 -> Format.short(duration)
                        else -> "Play"
                    },
                    onClick = { actions.togglePlay(e.id) },
                )
                if (position > 0 && duration > 0 && !e.played) {
                    Spacer(Modifier.width(10.dp))
                    LinearProgressIndicator(
                        progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                        modifier = Modifier.width(48.dp).height(4.dp),
                        strokeCap = StrokeCap.Round,
                        drawStopIndicator = {},
                    )
                }
                Spacer(Modifier.weight(1f))
                DownloadButton(item)
                IconButton(onClick = { if (item.inQueue) actions.removeFromQueue(e.id) else actions.queueLast(e.id) }) {
                    Icon(
                        if (item.inQueue) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                        contentDescription = if (item.inQueue) "Remove from Up Next" else "Add to Up Next",
                        tint = if (item.inQueue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (trailing != null) trailing() else EpisodeMenu(item, showPodcastLink = showPodcast)
            }
        }
    }
}

@Composable
fun PlayPill(isPlaying: Boolean, isBuffering: Boolean, label: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(start = 8.dp, end = 12.dp),
        modifier = Modifier.height(32.dp),
    ) {
        if (isBuffering) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "Pause" else "Play",
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
fun DownloadButton(item: EpisodeItem) {
    val actions = LocalActions.current
    val e = item.episode
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = {
            when (e.downloadState) {
                DownloadState.NONE, DownloadState.FAILED -> actions.download(e.id)
                DownloadState.QUEUED, DownloadState.DOWNLOADING -> actions.cancelDownload(e.id)
                DownloadState.DONE -> menu = true
            }
        }) {
            when (e.downloadState) {
                DownloadState.QUEUED -> Box(contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Icon(Icons.Filled.Stop, "Cancel download", Modifier.size(12.dp))
                }
                DownloadState.DOWNLOADING -> Box(contentAlignment = Alignment.Center) {
                    val total = e.fileSize
                    if (total > 0) {
                        CircularProgressIndicator(
                            progress = { (e.downloadedBytes.toFloat() / total).coerceIn(0f, 1f) },
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    }
                    Icon(Icons.Filled.Stop, "Cancel download", Modifier.size(12.dp))
                }
                DownloadState.DONE -> Icon(Icons.Filled.DownloadDone, "Downloaded", tint = MaterialTheme.colorScheme.primary)
                DownloadState.FAILED -> Icon(Icons.Filled.ErrorOutline, "Download failed, tap to retry", tint = MaterialTheme.colorScheme.error)
                else -> Icon(Icons.Outlined.Download, "Download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text("Remove download") },
                onClick = {
                    menu = false
                    actions.deleteDownload(e.id)
                },
            )
        }
    }
}

@Composable
fun EpisodeMenu(item: EpisodeItem, showPodcastLink: Boolean) {
    val actions = LocalActions.current
    val e = item.episode
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("Play next") }, onClick = { open = false; actions.queueNext(e.id) })
            if (item.inQueue) {
                DropdownMenuItem(text = { Text("Remove from Up Next") }, onClick = { open = false; actions.removeFromQueue(e.id) })
            } else {
                DropdownMenuItem(text = { Text("Add to end of Up Next") }, onClick = { open = false; actions.queueLast(e.id) })
            }
            DropdownMenuItem(
                text = { Text(if (e.played) "Mark as unplayed" else "Mark as played") },
                leadingIcon = { Icon(Icons.Filled.CheckCircle, null) },
                onClick = { open = false; actions.setPlayed(e.id, !e.played) },
            )
            DropdownMenuItem(
                text = { Text(if (e.starred) "Remove star" else "Star") },
                leadingIcon = { Icon(Icons.Filled.Star, null) },
                onClick = { open = false; actions.setStarred(e.id, !e.starred) },
            )
            if (showPodcastLink) {
                DropdownMenuItem(text = { Text("Go to podcast") }, onClick = { open = false; actions.openPodcast(e.podcastId) })
            }
            DropdownMenuItem(text = { Text("Share") }, onClick = { open = false; actions.share(item) })
        }
    }
}

@Composable
fun CircleDot(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier.size(8.dp)) { drawCircle(color = color) }
}

