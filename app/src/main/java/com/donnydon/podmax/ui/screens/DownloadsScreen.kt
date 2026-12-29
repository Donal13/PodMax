package com.donnydon.podmax.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.data.db.DownloadState
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.data.settings.DownloadSort
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.EpisodeRow
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import com.donnydon.podmax.ui.components.SectionHeader
import kotlinx.coroutines.launch

/** The downloads of one podcast. */
private class DownloadGroup(val podcastId: Long, val episodes: List<EpisodeItem>) {
    val title get() = episodes.first().podcastTitle
    val artwork get() = episodes.first().podcastArtwork
    val ids = episodes.map { it.id }
    val bytes = episodes.sumOf { it.episode.downloadedBytes }
}

private val sortLabels = listOf(
    DownloadSort.BY_PODCAST to "By podcast",
    DownloadSort.NEWEST to "Newest episodes",
    DownloadSort.OLDEST to "Oldest episodes",
    DownloadSort.LARGEST to "Largest files",
    DownloadSort.RECENTLY_DOWNLOADED to "Recently downloaded",
)

@Composable
fun DownloadsScreen() {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val flow = remember { c.db.episodeDao().observeDownloads() }
    val downloads by flow.collectAsStateWithLifecycle(initialValue = null)
    val player by c.player.state.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }
    var confirmSelected by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(listOf<Long>()) }
    /** Episodes picked for removal, or null when not picking. */
    var picked by remember { mutableStateOf<Set<Long>?>(null) }

    val active = downloads.orEmpty().filter { it.episode.downloadState != DownloadState.DONE }
    // Observed newest first.
    val done = downloads.orEmpty().filter { it.episode.downloadState == DownloadState.DONE }
    val bytes = done.sumOf { it.episode.downloadedBytes }
    val sort = settings.downloadSort
    val sorted = remember(done, sort) {
        when (sort) {
            DownloadSort.BY_PODCAST, DownloadSort.NEWEST -> done
            DownloadSort.OLDEST -> done.reversed()
            DownloadSort.LARGEST -> done.sortedByDescending { it.episode.downloadedBytes }
            DownloadSort.RECENTLY_DOWNLOADED -> done.sortedByDescending { it.episode.downloadedAt }
        }
    }
    val groups = remember(done) { done.groupBy { it.episode.podcastId }.map { (id, list) -> DownloadGroup(id, list) } }

    val selecting = picked != null
    val chosen = done.filter { it.id in picked.orEmpty() }
    val chosenBytes = chosen.sumOf { it.episode.downloadedBytes }

    fun toggle(ids: List<Long>) {
        val current = picked.orEmpty()
        picked = if (current.containsAll(ids)) current - ids.toSet() else current + ids
    }

    BackHandler(enabled = selecting) { picked = null }

    ScreenScaffold(
        title = if (selecting) "${chosen.size} selected · ${Format.bytes(chosenBytes)}" else "Downloads",
        navigationIcon = if (selecting) {
            { IconButton(onClick = { picked = null }) { Icon(Icons.Filled.Close, "Stop selecting") } }
        } else null,
        actions = {
            if (selecting) {
                IconButton(onClick = { toggle(done.map { it.id }) }) { Icon(Icons.Filled.SelectAll, "Select all") }
                IconButton(onClick = { confirmSelected = true }, enabled = chosen.isNotEmpty()) {
                    Icon(Icons.Filled.Delete, "Remove selected")
                }
                return@ScreenScaffold
            }
            Box {
                IconButton(onClick = { sortMenu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, "Sort") }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    sortLabels.forEach { (value, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            trailingIcon = { if (sort == value) Icon(Icons.Filled.Check, null) },
                            onClick = {
                                sortMenu = false
                                c.scope.launch { c.settings.setDownloadSort(value) }
                            },
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Select") }, enabled = done.isNotEmpty(), onClick = {
                        menu = false
                        picked = emptySet()
                    })
                    DropdownMenuItem(text = { Text("Remove played downloads") }, onClick = {
                        menu = false
                        c.scope.launch {
                            val (removed, starred) = c.downloads.deletePlayed()
                            val kept = if (starred > 0) ", kept $starred starred" else ""
                            actions.message(
                                when (removed) {
                                    0 -> "No played downloads to remove$kept"
                                    1 -> "Removed 1 download$kept"
                                    else -> "Removed $removed downloads$kept"
                                }
                            )
                        }
                    })
                    DropdownMenuItem(text = { Text("Remove all downloads") }, onClick = {
                        menu = false
                        confirmAll = true
                    })
                }
            }
        },
    ) { padding ->
        if (downloads != null && downloads!!.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.DownloadForOffline,
                title = "No downloads",
                message = "Download episodes to listen without a connection." +
                    if (settings.wifiOnlyDownloads) " Downloads only run on Wi-Fi (change this in Settings)." else "",
                modifier = Modifier.padding(padding),
            )
            return@ScreenScaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            if (active.isNotEmpty()) {
                item(key = "active-header") {
                    SectionHeader(
                        "In progress" + if (settings.wifiOnlyDownloads) " · waits for Wi-Fi" else ""
                    )
                }
                items(active, key = { it.id }) { item ->
                    EpisodeRow(item, player, showPodcast = true)
                    HorizontalDivider(Modifier.padding(start = 84.dp))
                }
            }
            if (done.isNotEmpty()) {
                item(key = "done-header") { StorageHeader(done.size, bytes, settings.storageCapBytes) }
                if (sort == DownloadSort.BY_PODCAST) {
                    groups.forEach { group ->
                        val open = groups.size == 1 || group.podcastId in expanded
                        item(key = "group-${group.podcastId}") {
                            GroupHeader(
                                group,
                                open = open,
                                canCollapse = groups.size > 1,
                                picked = picked,
                                onToggle = {
                                    expanded = if (open) expanded - group.podcastId else expanded + group.podcastId
                                },
                                onSelect = { toggle(group.ids) },
                            )
                            HorizontalDivider(Modifier.padding(start = 16.dp))
                        }
                        if (open) {
                            items(group.episodes, key = { it.id }) { item ->
                                EpisodeRow(
                                    item, player,
                                    showPodcast = false,
                                    note = Format.bytes(item.episode.downloadedBytes),
                                    selected = picked?.contains(item.id),
                                    onSelect = { toggle(listOf(item.id)) },
                                )
                                HorizontalDivider(Modifier.padding(start = 84.dp))
                            }
                        }
                    }
                } else {
                    items(sorted, key = { it.id }) { item ->
                        EpisodeRow(
                            item, player,
                            showPodcast = true,
                            note = Format.bytes(item.episode.downloadedBytes),
                            selected = picked?.contains(item.id),
                            onSelect = { toggle(listOf(item.id)) },
                        )
                        HorizontalDivider(Modifier.padding(start = 84.dp))
                    }
                }
            }
        }
    }

    if (confirmSelected) {
        RemoveDialog(
            title = if (chosen.size == 1) "Remove 1 download?" else "Remove ${chosen.size} downloads?",
            bytes = chosenBytes,
            onDismiss = { confirmSelected = false },
        ) {
            confirmSelected = false
            picked = null
            actions.removeDownloads(chosen.map { it.id })
        }
    }
    if (confirmAll) {
        RemoveDialog(
            title = "Remove all downloads?",
            bytes = bytes,
            onDismiss = { confirmAll = false },
        ) {
            confirmAll = false
            c.scope.launch { c.downloads.deleteAll() }
        }
    }
}

@Composable
private fun StorageHeader(count: Int, bytes: Long, capBytes: Long) {
    val used = Format.bytes(bytes) + if (capBytes > 0) " of ${Format.bytes(capBytes)}" else ""
    Column {
        SectionHeader("Downloaded · $count · $used")
        if (capBytes > 0) {
            LinearProgressIndicator(
                progress = { (bytes.toFloat() / capBytes).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(4.dp),
                drawStopIndicator = {},
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GroupHeader(
    group: DownloadGroup,
    open: Boolean,
    canCollapse: Boolean,
    picked: Set<Long>?,
    onToggle: () -> Unit,
    onSelect: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onToggle, onLongClickLabel = "Select all of this podcast", onLongClick = onSelect)
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (picked != null) {
            val count = group.ids.count { it in picked }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                TriStateCheckbox(
                    state = when (count) {
                        0 -> ToggleableState.Off
                        group.ids.size -> ToggleableState.On
                        else -> ToggleableState.Indeterminate
                    },
                    onClick = onSelect,
                )
            }
        } else {
            PodcastArt(group.artwork, 48.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(group.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                (if (group.episodes.size == 1) "1 episode" else "${group.episodes.size} episodes") +
                    " · ${Format.bytes(group.bytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (canCollapse) {
            Icon(
                if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (open) "Hide episodes" else "Show episodes",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RemoveDialog(title: String, bytes: Long, onDismiss: () -> Unit, onRemove: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(
                "This frees ${Format.bytes(bytes)}. Episodes stay in your library and can still be streamed.",
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = { TextButton(onClick = onRemove) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
