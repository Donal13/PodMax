package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.EpisodeRow
import com.donnydon.podmax.ui.components.ScreenScaffold

private enum class LatestFilter(val label: String) {
    ALL("All"),
    UNPLAYED("Unplayed"),
    IN_PROGRESS("In progress"),
    DOWNLOADED("Downloaded"),
    STARRED("Starred"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LatestScreen() {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val dao = c.db.episodeDao()
    var filter by rememberSaveable { mutableStateOf(LatestFilter.ALL) }
    val flow = remember(filter) {
        when (filter) {
            LatestFilter.IN_PROGRESS -> dao.observeInProgress()
            LatestFilter.STARRED -> dao.observeStarred()
            else -> dao.observeLatest(500)
        }
    }
    val source by flow.collectAsStateWithLifecycle(initialValue = null)
    val player by c.player.state.collectAsStateWithLifecycle()
    val refreshing by c.repository.refreshing.collectAsStateWithLifecycle()
    val episodes = remember(source, filter) {
        val list = source.orEmpty()
        when (filter) {
            LatestFilter.UNPLAYED -> list.filter { !it.episode.played }
            LatestFilter.DOWNLOADED -> list.filter { it.isDownloaded }
            else -> list
        }
    }

    ScreenScaffold(
        title = "New episodes",
        actions = {
            IconButton(onClick = { refreshAll(c, actions) }, enabled = !refreshing) {
                Icon(Icons.Filled.Refresh, contentDescription = "Check for new episodes")
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LatestFilter.entries.forEach { f ->
                    FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                }
            }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = { refreshAll(c, actions) },
                modifier = Modifier.fillMaxSize(),
            ) {
                if (source != null && episodes.isEmpty()) {
                    EmptyState(
                        icon = Icons.Filled.NewReleases,
                        title = when (filter) {
                            LatestFilter.STARRED -> "No starred episodes"
                            LatestFilter.IN_PROGRESS -> "Nothing in progress"
                            LatestFilter.DOWNLOADED -> "No downloaded episodes"
                            else -> "No episodes yet"
                        },
                        message = when (filter) {
                            LatestFilter.STARRED -> "Star episodes from their menu to keep them here."
                            LatestFilter.IN_PROGRESS -> "Episodes you've started will show up here."
                            else -> "New episodes from podcasts you follow appear here."
                        },
                    )
                } else {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(episodes, key = { it.id }) { item ->
                            EpisodeRow(item, player, showPodcast = true)
                            HorizontalDivider(Modifier.padding(start = 84.dp))
                        }
                    }
                }
            }
        }
    }
}
