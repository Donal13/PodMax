package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.db.PodcastWithCounts
import com.donnydon.podmax.data.feedProblem
import com.donnydon.podmax.data.settings.LibrarySort
import com.donnydon.podmax.ui.EpisodeActions
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.LocalNav
import com.donnydon.podmax.ui.Routes
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import com.donnydon.podmax.ui.navigateToTab
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen() {
    val c = LocalContainer.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val subsFlow = remember { c.db.podcastDao().observeSubscriptions() }
    val subs by subsFlow.collectAsStateWithLifecycle(initialValue = null)
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val refreshing by c.repository.refreshing.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val restore = rememberRestore()
    var addDialog by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    val folders = rememberFolders().orEmpty()
    var chosenFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val folder = chosenFolder?.takeIf { it in folders }

    val sorted = remember(subs, settings.librarySort, folders, folder) {
        val list = subs.orEmpty().filter { folder == null || it.podcast.id in folders.getValue(folder) }
        when (settings.librarySort) {
            LibrarySort.RECENTLY_UPDATED -> list.sortedByDescending { it.podcast.latestEpisodeAt }
            LibrarySort.TITLE -> list.sortedBy { it.podcast.title.lowercase().removePrefix("the ") }
            LibrarySort.DATE_ADDED -> list.sortedByDescending { it.podcast.subscribedAt }
        }
    }

    ScreenScaffold(
        title = "Library",
        actions = {
            IconButton(onClick = { refreshAll(c, actions) }, enabled = !refreshing) {
                Icon(Icons.Filled.Refresh, contentDescription = "Check for new episodes")
            }
            Box {
                IconButton(onClick = { sortMenu = true }) {
                    Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "Sort")
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    listOf(
                        LibrarySort.RECENTLY_UPDATED to "Recently updated",
                        LibrarySort.TITLE to "Name",
                        LibrarySort.DATE_ADDED to "Date added",
                    ).forEach { (sort, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            trailingIcon = { if (settings.librarySort == sort) Icon(Icons.Filled.Check, null) },
                            onClick = {
                                sortMenu = false
                                scope.launch { c.settings.setLibrarySort(sort) }
                            },
                        )
                    }
                }
            }
            Box {
                IconButton(onClick = { overflow = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                    DropdownMenuItem(
                        text = { Text("Add podcast by link") },
                        leadingIcon = { Icon(Icons.Filled.Link, null) },
                        onClick = { overflow = false; addDialog = true },
                    )
                    DropdownMenuItem(
                        text = { Text("Folders") },
                        leadingIcon = { Icon(Icons.Filled.Folder, null) },
                        onClick = { overflow = false; nav.navigate(Routes.FOLDERS) },
                    )
                    DropdownMenuItem(
                        text = { Text("Bookmarks") },
                        leadingIcon = { Icon(Icons.Filled.Bookmark, null) },
                        onClick = { overflow = false; nav.navigate(Routes.BOOKMARKS) },
                    )
                    DropdownMenuItem(
                        text = { Text("Listening history") },
                        leadingIcon = { Icon(Icons.Filled.History, null) },
                        onClick = { overflow = false; nav.navigate(Routes.HISTORY) },
                    )
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        leadingIcon = { Icon(Icons.Filled.Settings, null) },
                        onClick = { overflow = false; nav.navigate(Routes.SETTINGS) },
                    )
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { refreshAll(c, actions) },
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            val list = subs
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(
                    icon = Icons.Filled.Podcasts,
                    title = "No podcasts yet",
                    message = "Search for shows in Discover, paste a link, or import an OPML file from another app. " +
                        "Had PodMax before? Restore your backup.",
                ) {
                    Button(onClick = { (nav as NavHostController).navigateToTab(Routes.DISCOVER) }) { Text("Find podcasts") }
                    TextButton(onClick = { addDialog = true }) { Text("Add by link") }
                    TextButton(onClick = restore) { Text("Restore a backup") }
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (folders.isNotEmpty()) item(key = "folders", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(selected = folder == null, onClick = { chosenFolder = null }, label = { Text("All") })
                            folders.keys.forEach { name ->
                                FilterChip(selected = folder == name, onClick = { chosenFolder = name }, label = { Text(name) })
                            }
                        }
                    }
                    items(sorted, key = { it.podcast.id }) { p ->
                        PodcastTile(p) { nav.navigate(Routes.podcast(p.podcast.id)) }
                    }
                }
            }
        }
    }

    if (addDialog) {
        AddFeedDialog(
            onDismiss = { addDialog = false },
            onAdd = { url ->
                addDialog = false
                nav.navigate(Routes.preview(url))
            },
        )
    }
}

fun refreshAll(c: AppContainer, actions: EpisodeActions) {
    c.scope.launch {
        val count = c.repository.refreshAll(notify = false)
        actions.message(
            when (count) {
                0 -> "No new episodes"
                1 -> "1 new episode"
                else -> "$count new episodes"
            }
        )
    }
}

@Composable
private fun PodcastTile(p: PodcastWithCounts, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Box {
            PodcastArt(
                p.podcast.artworkUrl,
                size = 400.dp,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                corner = 14.dp,
            )
            if (p.newCount > 0) {
                Badge(
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    containerColor = MaterialTheme.colorScheme.primary,
                ) { Text(if (p.newCount > 99) "99+" else "${p.newCount}") }
            }
            if (remember(p.podcast) { p.podcast.feedProblem(System.currentTimeMillis()) } != null) {
                Badge(
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                    containerColor = MaterialTheme.colorScheme.error,
                ) { Icon(Icons.Filled.PriorityHigh, "Feed stopped working", Modifier.size(12.dp)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            p.podcast.title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AddFeedDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add podcast by link") },
        text = {
            Column {
                Text(
                    "Paste the podcast's RSS link, its website, or a link from Apple Podcasts.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Private links from Patreon and other memberships work too.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    singleLine = true,
                    placeholder = { Text("https://…") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { if (url.isNotBlank()) onAdd(url.trim()) }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(url.trim()) }, enabled = url.isNotBlank()) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
