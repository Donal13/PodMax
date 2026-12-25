package com.donnydon.podmax.ui.screens

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.LocalNav
import com.donnydon.podmax.ui.ShowNotes
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.EpisodeRow
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private enum class EpisodeFilter(val label: String) { ALL("All"), UNPLAYED("Unplayed"), DOWNLOADED("Downloaded") }

/** Opens any feed link: shows the podcast (not yet followed) once the feed has loaded. */
@Composable
fun PreviewScreen(url: String) {
    val c = LocalContainer.current
    var attempt by remember { mutableStateOf(0) }
    var result by remember { mutableStateOf<Result<Long>?>(null) }
    LaunchedEffect(url, attempt) {
        result = null
        result = runCatching { c.repository.loadFeed(url) }
    }
    val r = result
    when {
        r == null -> ScreenScaffold(title = "Loading…", showBack = true) { padding ->
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        r.isSuccess -> PodcastScreen(r.getOrThrow())
        else -> ScreenScaffold(title = "Podcast", showBack = true) { padding ->
            EmptyState(
                icon = Icons.Filled.ErrorOutline,
                title = "Couldn't load this podcast",
                message = (r.exceptionOrNull()?.message ?: "Unknown error") + "\n\n$url",
                modifier = Modifier.padding(padding),
            ) {
                Button(onClick = { attempt++ }) { Text("Try again") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastScreen(podcastId: Long) {
    val c = LocalContainer.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val podcastFlow = remember(podcastId) { c.db.podcastDao().observe(podcastId) }
    val podcast by podcastFlow.collectAsStateWithLifecycle(initialValue = null)
    val episodesFlow = remember(podcastId) { c.db.episodeDao().observeForPodcast(podcastId) }
    val episodes by episodesFlow.collectAsStateWithLifecycle(initialValue = null)
    val player by c.player.state.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(EpisodeFilter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var settingsSheet by remember { mutableStateOf(false) }
    var confirmUnsubscribe by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var descriptionExpanded by remember { mutableStateOf(false) }

    // Refresh a stale feed quietly when opened; clear "new" markers when leaving.
    LaunchedEffect(podcast?.id) {
        val p = podcast ?: return@LaunchedEffect
        if (p.subscribed && System.currentTimeMillis() - p.lastRefreshAt > 30 * 60_000L) {
            runCatching { c.repository.refreshPodcast(p) }
        }
    }
    DisposableEffect(podcastId) {
        onDispose { c.scope.launch { c.repository.clearNew(podcastId) } }
    }

    val p = podcast
    val shown = remember(episodes, filter, query, p?.newestFirst) {
        var list = episodes.orEmpty()
        list = when (filter) {
            EpisodeFilter.UNPLAYED -> list.filter { !it.episode.played }
            EpisodeFilter.DOWNLOADED -> list.filter { it.isDownloaded }
            EpisodeFilter.ALL -> list
        }
        if (query.isNotBlank()) {
            val q = query.trim().lowercase()
            list = list.filter { it.episode.title.lowercase().contains(q) || it.episode.description.lowercase().contains(q) }
        }
        if (p?.newestFirst == false) list.reversed() else list
    }

    ScreenScaffold(
        title = p?.title.orEmpty(),
        showBack = true,
        actions = {
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                Icon(Icons.Filled.Search, "Search episodes")
            }
            if (p?.subscribed == true) {
                IconButton(onClick = { settingsSheet = true }) { Icon(Icons.Filled.Tune, "Podcast settings") }
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Refresh") }, leadingIcon = { Icon(Icons.Filled.Refresh, null) }, onClick = {
                        menu = false
                        val current = p ?: return@DropdownMenuItem
                        refreshing = true
                        c.scope.launch {
                            val r = runCatching { c.repository.refreshPodcast(current, markNew = current.subscribed) }
                            refreshing = false
                            actions.message(
                                r.fold({ if (it.isEmpty()) "Up to date" else "${it.size} new episodes" }, { "Couldn't refresh: ${it.message}" })
                            )
                        }
                    })
                    DropdownMenuItem(text = { Text("Mark all as played") }, onClick = {
                        menu = false
                        c.scope.launch { c.repository.markAllPlayed(podcastId) }
                    })
                    DropdownMenuItem(text = { Text("Share feed link") }, onClick = {
                        menu = false
                        p?.let {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "${it.title}\n${it.feedUrl}")
                            context.startActivity(Intent.createChooser(send, null))
                        }
                    })
                    if (p?.subscribed == true) {
                        DropdownMenuItem(text = { Text("Unfollow") }, onClick = {
                            menu = false
                            confirmUnsubscribe = true
                        })
                    }
                }
            }
        },
    ) { padding ->
        if (p == null) return@ScreenScaffold
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "header") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PodcastArt(p.artworkUrl, 112.dp, corner = 16.dp)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (p.author.isNotBlank()) {
                                Text(
                                    p.author,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            if (p.subscribed) {
                                FilledTonalButton(onClick = { confirmUnsubscribe = true }) {
                                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Following")
                                }
                            } else {
                                Button(onClick = { c.scope.launch { c.repository.subscribe(p.id) } }) {
                                    Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Follow")
                                }
                            }
                        }
                    }
                    val description = remember(p.description) { ShowNotes.plain(p.description) }
                    if (description.isNotBlank()) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            description,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = if (descriptionExpanded) Int.MAX_VALUE else 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.animateContentSize().clickable { descriptionExpanded = !descriptionExpanded },
                        )
                    }
                    if (refreshing) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Checking for new episodes…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            item(key = "filters") {
                Column {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        EpisodeFilter.entries.forEach { f ->
                            FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                        }
                        TextButton(onClick = {
                            c.scope.launch { c.repository.updatePodcast(p.copy(newestFirst = !p.newestFirst)) }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (p.newestFirst) "Newest first" else "Oldest first")
                        }
                    }
                    if (searching) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            placeholder = { Text("Search this podcast") },
                            leadingIcon = { Icon(Icons.Filled.Search, null) },
                            trailingIcon = {
                                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Clear") }
                            },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        "${shown.size} of ${episodes?.size ?: 0} episodes",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            items(shown, key = { it.id }) { item ->
                EpisodeRow(item, player, showPodcast = false)
                HorizontalDivider(Modifier.padding(start = 84.dp))
            }
        }
    }

    if (settingsSheet && p != null) {
        PodcastSettingsSheet(p, onDismiss = { settingsSheet = false })
    }
    if (confirmUnsubscribe && p != null) {
        AlertDialog(
            onDismissRequest = { confirmUnsubscribe = false },
            title = { Text("Unfollow ${p.title}?") },
            text = { Text("Its downloaded episodes will be removed from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnsubscribe = false
                    c.scope.launch { c.repository.unsubscribe(p.id) }
                    nav.popBackStack()
                }) { Text("Unfollow") }
            },
            dismissButton = { TextButton(onClick = { confirmUnsubscribe = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PodcastSettingsSheet(p: PodcastEntity, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    fun save(update: PodcastEntity) {
        c.scope.launch { c.repository.updatePodcast(update) }
    }
    var speed by remember(p.id) { mutableFloatStateOf(p.playbackSpeed ?: settings.defaultSpeed) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                p.title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text("Download new episodes") },
                supportingContent = { Text(if (settings.wifiOnlyDownloads) "Over Wi-Fi" else "Over any connection") },
                trailingContent = { Switch(checked = p.autoDownload, onCheckedChange = { save(p.copy(autoDownload = it)) }) },
            )
            ListItem(
                headlineContent = { Text("Notify about new episodes") },
                trailingContent = { Switch(checked = p.notifyNewEpisodes, onCheckedChange = { save(p.copy(notifyNewEpisodes = it)) }) },
            )
            ListItem(
                headlineContent = { Text("Own playback speed") },
                supportingContent = {
                    Text(
                        if (p.playbackSpeed != null) Format.speed(p.playbackSpeed)
                        else "Uses your default (${Format.speed(settings.defaultSpeed)})"
                    )
                },
                trailingContent = {
                    Switch(
                        checked = p.playbackSpeed != null,
                        onCheckedChange = { save(p.copy(playbackSpeed = if (it) speed else null)) },
                    )
                },
            )
            if (p.playbackSpeed != null) {
                Slider(
                    value = speed,
                    onValueChange = { speed = (it * 20).roundToInt() / 20f },
                    onValueChangeFinished = { save(p.copy(playbackSpeed = speed)) },
                    valueRange = 0.5f..3f,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            SecondsStepper("Skip intro", "Start new episodes this far in", p.skipIntroSec) { save(p.copy(skipIntroSec = it)) }
            SecondsStepper("Skip outro", "Finish episodes this long before the end", p.skipOutroSec) { save(p.copy(skipOutroSec = it)) }
        }
    }
}

@Composable
private fun SecondsStepper(title: String, summary: String, value: Int, onChange: (Int) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(if (value == 0) "Off" else "$summary: ${value}s") },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { onChange((value - 5).coerceAtLeast(0)) }, enabled = value > 0) { Text("−5") }
                Text("${value}s", style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { onChange((value + 5).coerceAtMost(600)) }) { Text("+5") }
            }
        },
    )
}
