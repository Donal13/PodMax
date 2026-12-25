package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.data.db.DownloadState
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.EpisodeRow
import com.donnydon.podmax.ui.components.ScreenScaffold
import com.donnydon.podmax.ui.components.SectionHeader
import kotlinx.coroutines.launch

@Composable
fun DownloadsScreen() {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val flow = remember { c.db.episodeDao().observeDownloads() }
    val downloads by flow.collectAsStateWithLifecycle(initialValue = null)
    val bytesFlow = remember { c.db.episodeDao().observeDownloadedBytes() }
    val bytes by bytesFlow.collectAsStateWithLifecycle(initialValue = 0L)
    val player by c.player.state.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var confirmAll by remember { mutableStateOf(false) }

    val active = downloads.orEmpty().filter { it.episode.downloadState != DownloadState.DONE }
    val done = downloads.orEmpty().filter { it.episode.downloadState == DownloadState.DONE }

    ScreenScaffold(
        title = "Downloads",
        actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Remove played downloads") }, onClick = {
                        menu = false
                        c.scope.launch {
                            val n = c.downloads.deletePlayed()
                            actions.message(if (n == 0) "No played downloads" else "Removed $n downloads")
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
                item(key = "done-header") {
                    SectionHeader("Downloaded · ${done.size} · ${Format.bytes(bytes)}")
                }
                items(done, key = { it.id }) { item ->
                    EpisodeRow(item, player, showPodcast = true)
                    HorizontalDivider(Modifier.padding(start = 84.dp))
                }
            }
        }
    }

    if (confirmAll) {
        AlertDialog(
            onDismissRequest = { confirmAll = false },
            title = { Text("Remove all downloads?") },
            text = {
                Text(
                    "This frees ${Format.bytes(bytes)}. Episodes stay in your library and can still be streamed.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmAll = false
                    c.scope.launch { c.downloads.deleteAll() }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmAll = false }) { Text("Cancel") } },
        )
    }
}
