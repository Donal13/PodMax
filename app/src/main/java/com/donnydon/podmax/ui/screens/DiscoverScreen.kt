package com.donnydon.podmax.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.RadioButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.search.Category
import com.donnydon.podmax.data.search.Countries
import com.donnydon.podmax.data.search.DirectoryEpisode
import com.donnydon.podmax.data.search.DirectoryPodcast
import com.donnydon.podmax.ui.EpisodeActions
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.LocalNav
import com.donnydon.podmax.ui.Routes
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import kotlinx.coroutines.launch
import java.text.Collator

@Composable
fun DiscoverScreen() {
    val c = LocalContainer.current
    val nav = LocalNav.current
    val vm: DiscoverViewModel = viewModel { DiscoverViewModel(c.directory, c.settings) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var addDialog by remember { mutableStateOf(false) }
    var countryDialog by remember { mutableStateOf(false) }
    val importOpml = rememberOpmlImport()
    val follow = rememberFollowState()

    ScreenScaffold(title = "Discover") { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "search") {
                OutlinedTextField(
                    value = vm.query,
                    onValueChange = { vm.query = it },
                    placeholder = { Text("Search podcasts and episodes") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (vm.query.isNotEmpty() || vm.searched != null) {
                            IconButton(onClick = { vm.clear() }) { Icon(Icons.Filled.Clear, "Clear") }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        focus.clearFocus()
                        vm.search()
                    }),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }

            if (vm.searched != null) {
                item(key = "kinds") {
                    ChipRow {
                        SearchKind.entries.forEach { kind ->
                            FilterChip(selected = vm.kind == kind, onClick = { vm.show(kind) }, label = { Text(kind.label) })
                        }
                    }
                }
                item(key = "results-header") { CountryHeader("Results", vm.country) { countryDialog = true } }
                when (vm.kind) {
                    SearchKind.PODCASTS -> loadable(
                        vm.podcasts,
                        failed = "Search failed. Check your connection and try again.",
                        onRetry = { vm.retry() },
                        empty = "Try other words, or add the show directly with its link.",
                    ) { results ->
                        items(results, key = { "r-" + it.feedUrl }) { p -> DirectoryRow(p, follow) }
                    }
                    SearchKind.EPISODES -> loadable(
                        vm.episodes,
                        failed = "Search failed. Check your connection and try again.",
                        onRetry = { vm.retry() },
                        empty = "Try other words, or search for the podcast instead.",
                    ) { results ->
                        items(results, key = { "e-" + it.feedUrl + "\n" + it.guid }) { e ->
                            EpisodeResultRow(e) { nav.navigate(Routes.preview(e)) }
                        }
                    }
                }
            } else {
                item(key = "add") {
                    ChipRow {
                        AssistChip(
                            onClick = { addDialog = true },
                            label = { Text("Add by link") },
                            leadingIcon = { Icon(Icons.Filled.Link, null, Modifier.size(18.dp)) },
                        )
                        AssistChip(
                            onClick = importOpml,
                            label = { Text("Import OPML") },
                            leadingIcon = { Icon(Icons.Filled.FileOpen, null, Modifier.size(18.dp)) },
                        )
                    }
                }
                item(key = "top-header") {
                    CountryHeader(vm.category?.let { "Top in ${it.label}" } ?: "Top podcasts", vm.country) { countryDialog = true }
                }
                item(key = "categories") {
                    ChipRow {
                        FilterChip(selected = vm.category == null, onClick = { vm.choose(null) }, label = { Text("All") })
                        Category.entries.forEach { category ->
                            FilterChip(
                                selected = vm.category == category,
                                onClick = { vm.choose(category) },
                                label = { Text(category.label) },
                            )
                        }
                    }
                }
                loadable(
                    vm.chart,
                    failed = "Couldn't load the charts.",
                    onRetry = { vm.loadChart() },
                    empty = "Apple has no chart for this category in ${Countries.name(vm.country)}.",
                ) { chart ->
                    items(chart, key = { "t-" + it.feedUrl }) { p -> DirectoryRow(p, follow) }
                }
                item(key = "privacy") {
                    Text(
                        "Search and charts come from Apple's public podcast directory. No account is used and nothing " +
                            "about you is sent beyond your search words, the category and the country.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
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
    if (countryDialog) {
        val settings by c.settings.settings.collectAsStateWithLifecycle()
        CountryDialog(
            chosen = settings.directoryCountry,
            onDismiss = { countryDialog = false },
            onChoose = {
                countryDialog = false
                vm.chooseCountry(it)
            },
        )
    }
}

/** Rows for a list that is being fetched, or what to show instead of it. */
private fun <T> LazyListScope.loadable(
    state: Loadable<List<T>>,
    failed: String,
    onRetry: () -> Unit,
    empty: String,
    rows: LazyListScope.(List<T>) -> Unit,
) {
    when (state) {
        Loadable.Loading -> item(key = "loading") {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        Loadable.Failed -> item(key = "failed") {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(failed, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onRetry) { Text("Try again") }
            }
        }
        is Loadable.Ready -> if (state.value.isEmpty()) {
            item(key = "none") {
                EmptyState(
                    icon = Icons.Filled.SearchOff,
                    title = "Nothing found",
                    message = empty,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
        } else rows(state.value)
    }
}

@Composable
private fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun CountryHeader(title: String, country: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        TextButton(onClick = onClick) {
            Text(Countries.name(country), maxLines = 1)
            Icon(Icons.Filled.ArrowDropDown, "Change country")
        }
    }
}

@Composable
private fun CountryDialog(chosen: String?, onDismiss: () -> Unit, onChoose: (String?) -> Unit) {
    var filter by remember { mutableStateOf("") }
    val countries = remember { Countries.all.map { it to Countries.name(it) }.sortedWith(compareBy(Collator.getInstance()) { it.second }) }
    val shown = countries.filter { it.second.contains(filter.trim(), ignoreCase = true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Charts and search from") },
        text = {
            Column {
                OutlinedTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    placeholder = { Text("Find a country") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.height(320.dp)) {
                    if (filter.isBlank()) item(key = "phone") {
                        CountryOption("Same as phone (${Countries.name(Countries.resolve(null))})", chosen == null) { onChoose(null) }
                    }
                    items(shown, key = { it.first }) { (code, name) ->
                        CountryOption(name, chosen == code) { onChoose(code) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun CountryOption(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(name, Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun EpisodeResultRow(e: DirectoryEpisode, onOpen: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PodcastArt(e.artworkUrl, 56.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                e.podcastTitle,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(e.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val about = listOfNotNull(
                Format.date(e.pubDate).ifBlank { null },
                if (e.durationMs > 0) Format.short(e.durationMs) else null,
            ).joinToString(" · ")
            if (about.isNotEmpty()) {
                Text(
                    about,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Which podcasts are followed or being added right now, for [DirectoryRow]. */
internal class FollowState(
    val followed: List<String>,
    val busy: Map<String, Boolean>,
    val open: (DirectoryPodcast) -> Unit,
    val follow: (DirectoryPodcast) -> Unit,
)

@Composable
internal fun rememberFollowState(): FollowState {
    val c = LocalContainer.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val flow = remember { c.db.podcastDao().observeSubscribedFeedUrls() }
    val followed by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val busy = remember { mutableStateMapOf<String, Boolean>() }
    return FollowState(
        followed, busy,
        open = { nav.navigate(Routes.preview(it.feedUrl)) },
        follow = { quickSubscribe(c, actions, it, busy) },
    )
}

private fun quickSubscribe(
    c: AppContainer,
    actions: EpisodeActions,
    p: DirectoryPodcast,
    busy: MutableMap<String, Boolean>,
) {
    busy[p.feedUrl] = true
    c.scope.launch {
        runCatching { c.repository.subscribeToUrl(p.feedUrl) }
            .onSuccess { actions.message("Following ${p.title}") }
            .onFailure { actions.message("Couldn't load ${p.title}'s feed") }
        busy.remove(p.feedUrl)
    }
}

@Composable
internal fun DirectoryRow(p: DirectoryPodcast, state: FollowState) {
    val subscribed = p.feedUrl in state.followed
    val busy = state.busy[p.feedUrl] == true
    val onOpen = { state.open(p) }
    val onSubscribe = { state.follow(p) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PodcastArt(p.artworkUrl, 64.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val about = listOfNotNull(p.author.ifBlank { null }, p.genre).joinToString(" · ")
            if (about.isNotEmpty()) {
                Text(
                    about,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        when {
            busy -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            }
            subscribed -> IconButton(onClick = onOpen) {
                Icon(Icons.Filled.CheckCircle, "Following", tint = MaterialTheme.colorScheme.primary)
            }
            else -> IconButton(onClick = onSubscribe) {
                Icon(Icons.Filled.AddCircleOutline, "Follow")
            }
        }
    }
}

/** Returns a function that lets the listener pick an OPML file and subscribes to its feeds. */
@Composable
fun rememberOpmlImport(): () -> Unit {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        actions.message("Importing subscriptions…")
        c.scope.launch {
            val result = runCatching {
                context.contentResolver.openInputStream(uri)!!.use { input ->
                    c.repository.importOpml(input) { _, _ -> }
                }
            }
            result.onSuccess { (ok, failed) ->
                actions.message(
                    if (failed == 0) "Imported $ok podcasts" else "Imported $ok podcasts, $failed couldn't be loaded"
                )
            }.onFailure { actions.message("That file couldn't be read as OPML") }
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}
