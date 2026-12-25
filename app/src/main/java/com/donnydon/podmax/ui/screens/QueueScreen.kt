package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.EpisodeRow
import com.donnydon.podmax.ui.components.ScreenScaffold
import com.donnydon.podmax.ui.components.SectionHeader
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun QueueScreen() {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val queueFlow = remember { c.db.episodeDao().observeQueue() }
    val queue by queueFlow.collectAsStateWithLifecycle(initialValue = null)
    val player by c.player.state.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val currentId = if (player.episodeId > 0) player.episodeId else settings.lastEpisodeId
    val currentFlow = remember(currentId) { c.db.episodeDao().observeItem(currentId) }
    val current by currentFlow.collectAsStateWithLifecycle(initialValue = null)
    var confirmClear by remember { mutableStateOf(false) }

    // Local copy so drags feel instant; written back when the drag ends.
    var list by remember { mutableStateOf<List<EpisodeItem>>(emptyList()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(queue) { if (!dragging) list = queue.orEmpty() }

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIndex = list.indexOfFirst { it.id == from.key }
        val toIndex = list.indexOfFirst { it.id == to.key }
        if (fromIndex >= 0 && toIndex >= 0) {
            list = list.toMutableList().apply { add(toIndex, removeAt(fromIndex)) }
        }
    }

    ScreenScaffold(
        title = "Up Next",
        actions = {
            if (list.isNotEmpty()) {
                IconButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Filled.ClearAll, contentDescription = "Clear Up Next")
                }
            }
        },
    ) { padding ->
        if (queue != null && list.isEmpty() && current == null) {
            EmptyState(
                icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                title = "Nothing up next",
                message = "Add episodes with the queue button and they'll play one after another.",
                modifier = Modifier.padding(padding),
            )
            return@ScreenScaffold
        }
        LazyColumn(state = listState, modifier = Modifier.padding(padding).fillMaxSize()) {
            current?.let { item ->
                item(key = "now-header") { SectionHeader("Now playing") }
                item(key = "now") { EpisodeRow(item, player, showPodcast = true) }
            }
            item(key = "next-header") {
                val remaining = list.sumOf { (it.episode.durationMs - it.episode.positionMs).coerceAtLeast(0) }
                SectionHeader(
                    if (list.isEmpty()) "Up next" else "Up next · ${list.size} · ${Format.short(remaining)}"
                )
                if (list.isEmpty()) {
                    Text(
                        "Your queue is empty.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            items(list, key = { it.id }) { item ->
                ReorderableItem(reorderState, key = item.id) { isDragging ->
                    val dismiss = rememberSwipeToDismissBoxState()
                    SwipeToDismissBox(
                        state = dismiss,
                        enableDismissFromStartToEnd = false,
                        gesturesEnabled = !isDragging,
                        onDismiss = { if (it == SwipeToDismissBoxValue.EndToStart) actions.removeFromQueue(item.id) },
                        backgroundContent = {
                            Box(
                                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                                contentAlignment = Alignment.CenterEnd,
                            ) {
                                Icon(Icons.Filled.Delete, "Remove", tint = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        },
                    ) {
                        Surface(
                            tonalElevation = if (isDragging) 6.dp else 0.dp,
                            shadowElevation = if (isDragging) 6.dp else 0.dp,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                EpisodeRow(
                                    item,
                                    player,
                                    showPodcast = true,
                                    modifier = Modifier.weight(1f),
                                    trailing = {
                                        IconButton(
                                            onClick = {},
                                            modifier = Modifier.draggableHandle(
                                                onDragStarted = { dragging = true },
                                                onDragStopped = {
                                                    dragging = false
                                                    c.scope.launch { c.repository.reorderQueue(list.map { it.id }) }
                                                },
                                            ),
                                        ) {
                                            Icon(Icons.Filled.DragHandle, contentDescription = "Reorder")
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.fillMaxWidth().padding(start = 84.dp))
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Up Next?") },
            text = { Text("All ${list.size} episodes will be removed from the queue. Their downloads are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    c.scope.launch { c.repository.clearQueue() }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}
