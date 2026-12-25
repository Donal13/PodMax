package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.EpisodeRow
import com.donnydon.podmax.ui.components.ScreenScaffold
import kotlinx.coroutines.launch

@Composable
fun HistoryScreen() {
    val c = LocalContainer.current
    val flow = remember { c.db.episodeDao().observeHistory() }
    val history by flow.collectAsStateWithLifecycle(initialValue = null)
    val player by c.player.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = "Listening history",
        showBack = true,
        actions = {
            if (!history.isNullOrEmpty()) {
                IconButton(onClick = { confirm = true }) { Icon(Icons.Filled.DeleteSweep, "Clear history") }
            }
        },
    ) { padding ->
        val list = history ?: return@ScreenScaffold
        if (list.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.History,
                title = "No history",
                message = "Episodes you listen to appear here. History stays on this phone.",
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(list, key = { it.id }) { item ->
                    EpisodeRow(item, player, showPodcast = true)
                    HorizontalDivider(Modifier.padding(start = 84.dp))
                }
            }
        }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Clear listening history?") },
            text = { Text("Played status and saved positions are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    c.scope.launch { c.repository.clearHistory() }
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}
