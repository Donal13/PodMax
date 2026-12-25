package com.donnydon.podmax.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.search.DirectoryPodcast
import com.donnydon.podmax.data.search.PodcastDirectory
import com.donnydon.podmax.ui.EpisodeActions
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.LocalNav
import com.donnydon.podmax.ui.Routes
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import com.donnydon.podmax.ui.components.SectionHeader
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

class DiscoverViewModel(private val directory: PodcastDirectory) : ViewModel() {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<DirectoryPodcast>?>(null)
        private set
    var searching by mutableStateOf(false)
        private set
    var searchError by mutableStateOf<String?>(null)
        private set
    var top by mutableStateOf<List<DirectoryPodcast>?>(null)
        private set
    var topError by mutableStateOf(false)
        private set
    private var job: Job? = null

    init {
        loadTop()
    }

    fun loadTop() {
        topError = false
        viewModelScope.launch {
            runCatching { directory.top() }
                .onSuccess { top = it }
                .onFailure {
                    android.util.Log.w("Discover", "Charts failed", it)
                    topError = true
                }
        }
    }

    fun search() {
        val q = query.trim()
        if (q.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            searching = true
            searchError = null
            runCatching { directory.search(q) }
                .onSuccess { results = it }
                .onFailure { searchError = "Search failed. Check your connection and try again." }
            searching = false
        }
    }

    fun clear() {
        job?.cancel()
        query = ""
        results = null
        searchError = null
        searching = false
    }
}

@Composable
fun DiscoverScreen() {
    val c = LocalContainer.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val vm: DiscoverViewModel = viewModel { DiscoverViewModel(c.directory) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val subscribedFlow = remember { c.db.podcastDao().observeSubscribedFeedUrls() }
    val subscribed by subscribedFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val busy = remember { mutableStateMapOf<String, Boolean>() }
    var addDialog by remember { mutableStateOf(false) }
    val importOpml = rememberOpmlImport()

    ScreenScaffold(title = "Discover") { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "search") {
                OutlinedTextField(
                    value = vm.query,
                    onValueChange = { vm.query = it },
                    placeholder = { Text("Search podcasts") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (vm.query.isNotEmpty()) {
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
                Row(
                    Modifier.padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AssistChip(
                        onClick = { addDialog = true },
                        label = { Text("Add by RSS link") },
                        leadingIcon = { Icon(Icons.Filled.Link, null, Modifier.size(18.dp)) },
                    )
                    AssistChip(
                        onClick = importOpml,
                        label = { Text("Import OPML") },
                        leadingIcon = { Icon(Icons.Filled.FileOpen, null, Modifier.size(18.dp)) },
                    )
                }
            }

            val results = vm.results
            when {
                vm.searching -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                vm.searchError != null -> item(key = "error") {
                    Text(
                        vm.searchError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                results != null -> {
                    if (results.isEmpty()) {
                        item(key = "none") {
                            EmptyState(
                                icon = Icons.Filled.SearchOff,
                                title = "No podcasts found",
                                message = "Try other words, or add the show directly with its RSS link.",
                                modifier = Modifier.padding(top = 24.dp),
                            )
                        }
                    } else {
                        item(key = "results-header") { SectionHeader("Results") }
                        items(results, key = { "r-" + it.feedUrl }) { p ->
                            DirectoryRow(p, p.feedUrl in subscribed, busy[p.feedUrl] == true,
                                onOpen = { nav.navigate(Routes.preview(p.feedUrl)) },
                                onSubscribe = { quickSubscribe(c, actions, p, busy) })
                        }
                    }
                }
                else -> {
                    item(key = "top-header") {
                        SectionHeader("Top podcasts · " + Locale("", PodcastDirectory.defaultCountry().uppercase()).displayCountry)
                    }
                    val top = vm.top
                    when {
                        vm.topError -> item(key = "top-error") {
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                Text(
                                    "Couldn't load the charts.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                TextButton(onClick = { vm.loadTop() }) { Text("Try again") }
                            }
                        }
                        top == null -> item(key = "top-loading") {
                            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        }
                        else -> items(top, key = { "t-" + it.feedUrl }) { p ->
                            DirectoryRow(p, p.feedUrl in subscribed, busy[p.feedUrl] == true,
                                onOpen = { nav.navigate(Routes.preview(p.feedUrl)) },
                                onSubscribe = { quickSubscribe(c, actions, p, busy) })
                        }
                    }
                    item(key = "privacy") {
                        Text(
                            "Search and charts come from Apple's public podcast directory. " +
                                "No account is used and nothing about you is sent beyond your search words.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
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
private fun DirectoryRow(
    p: DirectoryPodcast,
    subscribed: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onSubscribe: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PodcastArt(p.artworkUrl, 64.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(p.author.ifBlank { null }, p.genre).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
