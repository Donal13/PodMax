package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.data.Chapter
import com.donnydon.podmax.data.Chapters
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.ShowNotes
import com.donnydon.podmax.ui.components.DownloadButton
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import com.donnydon.podmax.ui.components.SectionHeader

@Composable
fun EpisodeScreen(episodeId: Long) {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val uriHandler = LocalUriHandler.current
    val itemFlow = remember(episodeId) { c.db.episodeDao().observeItem(episodeId) }
    val item by itemFlow.collectAsStateWithLifecycle(initialValue = null)
    val player by c.player.state.collectAsStateWithLifecycle()
    val nowPlaying by c.nowPlaying.state.collectAsStateWithLifecycle()
    var jsonChapters by remember { mutableStateOf<List<Chapter>>(emptyList()) }
    LaunchedEffect(item?.episode?.chaptersUrl) {
        item?.episode?.chaptersUrl?.let { jsonChapters = Chapters.fetchJson(it) }
    }

    ScreenScaffold(
        title = "",
        showBack = true,
        actions = {
            val i = item
            if (i != null) {
                IconButton(onClick = { actions.setStarred(i.id, !i.episode.starred) }) {
                    Icon(
                        if (i.episode.starred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        contentDescription = if (i.episode.starred) "Remove star" else "Star",
                        tint = if (i.episode.starred) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { actions.share(i) }) { Icon(Icons.Filled.Share, "Share") }
            }
        },
    ) { padding ->
        val i = item ?: return@ScreenScaffold
        val e = i.episode
        val isCurrent = player.episodeId == e.id
        val playing = isCurrent && player.playWhenReady
        val position = if (isCurrent) player.positionMs else e.positionMs
        val duration = if (isCurrent && player.durationMs > 0) player.durationMs else e.durationMs
        val chapters = jsonChapters.ifEmpty {
            if (nowPlaying.episodeId == e.id) nowPlaying.chapters else emptyList()
        }

        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PodcastArt(i.artwork, 88.dp, corner = 14.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        i.podcastTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { actions.openPodcast(e.podcastId) },
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOfNotNull(
                            Format.date(e.pubDate).ifBlank { null },
                            if (duration > 0) Format.short(duration) else null,
                            if (e.fileSize > 0) Format.bytes(e.fileSize) else null,
                            if (e.season != null && e.episodeNumber != null) "S${e.season} E${e.episodeNumber}" else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SelectionContainer {
                Text(e.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(onClick = { actions.togglePlay(e.id) }) {
                    Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            playing -> "Pause"
                            position > 0 && duration > 0 && !e.played -> "Resume · ${Format.short(duration - position)} left"
                            else -> "Play"
                        }
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { if (i.inQueue) actions.removeFromQueue(e.id) else actions.queueLast(e.id) }) {
                    Icon(
                        if (i.inQueue) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                        contentDescription = if (i.inQueue) "Remove from Up Next" else "Add to Up Next",
                        tint = if (i.inQueue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DownloadButton(i)
                IconButton(onClick = { actions.setPlayed(e.id, !e.played) }) {
                    Icon(
                        if (e.played) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                        contentDescription = if (e.played) "Mark as unplayed" else "Mark as played",
                        tint = if (e.played) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (position > 0 && duration > 0 && !e.played) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val bookmarks = rememberBookmarks(e.id)
            if (bookmarks.isNotEmpty()) {
                SectionHeader("Bookmarks", inset = 0.dp)
                BookmarkRows(i, bookmarks) { actions.play(e.id, it) }
            }

            if (chapters.isNotEmpty()) {
                SectionHeader("Chapters", inset = 0.dp)
                val current = if (isCurrent) Chapters.indexAt(chapters, position) else -1
                chapters.forEachIndexed { index, ch ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { actions.play(e.id, ch.startMs) }
                            .padding(vertical = 8.dp),
                    ) {
                        Text(
                            Format.clock(ch.startMs),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.width(72.dp),
                        )
                        Text(
                            ch.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (index == current) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }

            if (e.description.isNotBlank()) {
                SectionHeader("Show notes", inset = 0.dp)
                val linkColor = MaterialTheme.colorScheme.primary
                val notes = remember(e.description, linkColor) {
                    ShowNotes.annotated(e.description, linkColor, LinkInteractionListener { link ->
                        val url = (link as? LinkAnnotation.Url)?.url ?: return@LinkInteractionListener
                        if (url.startsWith(ShowNotes.SEEK_SCHEME)) {
                            url.removePrefix(ShowNotes.SEEK_SCHEME).toLongOrNull()?.let { actions.play(episodeId, it) }
                        } else {
                            runCatching { uriHandler.openUri(url) }
                        }
                    })
                }
                SelectionContainer {
                    Text(notes, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
