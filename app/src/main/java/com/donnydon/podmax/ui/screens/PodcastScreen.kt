package com.donnydon.podmax.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Recommend
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.FeedProblem
import com.donnydon.podmax.data.PodcastRepository
import com.donnydon.podmax.data.db.AutoQueue
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.db.isPrivate
import com.donnydon.podmax.data.feed.Recommendations
import com.donnydon.podmax.data.feedProblem
import com.donnydon.podmax.data.net.FeedLogin
import com.donnydon.podmax.data.net.HttpStatusException
import com.donnydon.podmax.data.net.PrivateFeeds
import com.donnydon.podmax.data.search.DirectoryPodcast
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.LocalNav
import com.donnydon.podmax.ui.Routes
import com.donnydon.podmax.ui.ShowNotes
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.EpisodeRow
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private enum class EpisodeFilter(val label: String) { ALL("All"), UNPLAYED("Unplayed"), DOWNLOADED("Downloaded") }

/** An episode to open from a feed that isn't loaded yet, as the directory describes it. */
data class WantedEpisode(val guid: String, val title: String, val pubDate: Long)

/** Keeps what a link led to, so coming back to it doesn't load it all again. */
class PreviewViewModel(
    private val container: AppContainer,
    private val url: String,
    private val wanted: WantedEpisode?,
) : ViewModel() {
    var result by mutableStateOf<Result<PodcastRepository.Opened>?>(null)
        private set
    var episodeId by mutableStateOf<Long?>(null)
        private set
    var episodeMissing by mutableStateOf(false)
    var triedLogin by mutableStateOf(false)
        private set

    init {
        load()
    }

    fun load(login: FeedLogin? = null) {
        result = null
        viewModelScope.launch {
            val opened = runCatching { container.repository.open(url, login) }
            val podcast = opened.getOrNull() as? PodcastRepository.Opened.Podcast
            if (wanted != null && podcast != null) {
                episodeId = container.db.episodeDao().find(podcast.id, wanted.guid, wanted.title, wanted.pubDate)
                episodeMissing = episodeId == null
            }
            triedLogin = login != null
            result = opened
        }
    }
}

/**
 * Opens any link that leads to a podcast and shows it (not yet followed) once its feed has loaded,
 * or just the [wanted] episode.
 */
@Composable
fun PreviewScreen(url: String, wanted: WantedEpisode? = null) {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val vm: PreviewViewModel = viewModel { PreviewViewModel(c, url, wanted) }
    LaunchedEffect(vm.episodeMissing) {
        if (vm.episodeMissing) {
            actions.message("That episode isn't in the podcast's feed")
            vm.episodeMissing = false
        }
    }
    val r = vm.result
    when {
        r == null -> ScreenScaffold(title = "Loading…", showBack = true) { padding ->
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
        r.isSuccess -> when (val opened = r.getOrThrow()) {
            is PodcastRepository.Opened.Podcast -> vm.episodeId?.let { EpisodeScreen(it) } ?: PodcastScreen(opened.id)
            is PodcastRepository.Opened.Choice -> ChoiceScreen(opened.podcasts)
        }
        (r.exceptionOrNull() as? HttpStatusException)?.code == 401 ->
            ScreenScaffold(title = "Sign in", showBack = true) { padding ->
                SignInForm(PrivateFeeds.display(url), failedBefore = vm.triedLogin, Modifier.padding(padding)) { vm.load(it) }
            }
        else -> ScreenScaffold(title = "Podcast", showBack = true) { padding ->
            EmptyState(
                icon = Icons.Filled.ErrorOutline,
                title = "Couldn't load this podcast",
                message = (r.exceptionOrNull()?.message ?: "Unknown error") + "\n\n" + PrivateFeeds.display(url),
                modifier = Modifier.padding(padding),
            ) {
                Button(onClick = { vm.load() }) { Text("Try again") }
            }
        }
    }
}

/** The podcasts found on a website that has more than one. */
@Composable
private fun ChoiceScreen(podcasts: List<DirectoryPodcast>) {
    val follow = rememberFollowState()
    ScreenScaffold(title = "Podcasts on this site", showBack = true) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            items(podcasts, key = { it.feedUrl }) { DirectoryRow(it, follow) }
        }
    }
}

@Composable
private fun SignInForm(address: String, failedBefore: Boolean, modifier: Modifier, onSignIn: (FeedLogin) -> Unit) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Text(
            "This podcast needs a user name and password. They're kept on this phone and only sent to the podcast's host, " +
                "over a secure connection.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(4.dp))
        Text(address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (failedBefore) {
            Spacer(Modifier.height(12.dp))
            Text("That didn't work. Check the user name and password.", color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(12.dp))
        LoginFields(username, { username = it }, password, { password = it })
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                onSignIn(FeedLogin(username.trim(), password))
                password = "" // start clean if it turns out to be wrong
            },
            enabled = username.isNotBlank(),
        ) {
            Text("Sign in")
        }
    }
}

@Composable
private fun LoginFields(username: String, onUsername: (String) -> Unit, password: String, onPassword: (String) -> Unit) {
    OutlinedTextField(
        value = username,
        onValueChange = onUsername,
        label = { Text("User name") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = password,
        onValueChange = onPassword,
        label = { Text("Password") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Replaces a podcast's link or login, for example after a membership was renewed. */
@Composable
private fun ChangeLinkDialog(p: PodcastEntity, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val scope = rememberCoroutineScope()
    var link by remember { mutableStateOf("") }
    var username by remember { mutableStateOf(p.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun save() {
        val name = username.trim()
        val login = if (name.isEmpty()) null
        else FeedLogin(name, password.ifEmpty { p.password.orEmpty().takeIf { name == p.username }.orEmpty() })
        busy = true
        error = null
        scope.launch {
            runCatching { c.repository.changeFeedLink(p.id, link.ifBlank { p.feedUrl }, login) }
                .onSuccess {
                    actions.message("Link updated")
                    onDismiss()
                }
                .onFailure { e ->
                    error = if ((e as? HttpStatusException)?.code == 401) "The user name or password isn't right."
                    else e.message ?: "That didn't work."
                }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change link or sign-in") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Paste the new link, for example after renewing a membership. Your positions, stars and downloads stay.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    label = { Text("New link") },
                    supportingText = { Text("Leave empty to keep ${PrivateFeeds.display(p.feedUrl)}") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Text("Only if the feed asks for them:", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                LoginFields(username, { username = it }, password, { password = it })
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { save() }, enabled = !busy) { Text(if (busy) "Checking…" else "Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FeedProblemCard(problem: FeedProblem, onRetry: () -> Unit, onChangeLink: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Text("This feed stopped working", style = MaterialTheme.typography.titleSmall)
            Text(problem.message, style = MaterialTheme.typography.bodyMedium)
            Row {
                TextButton(onClick = onRetry) { Text("Try again") }
                if (problem.needsNewLink) TextButton(onClick = onChangeLink) { Text("Change link") }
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
    var changeLink by remember { mutableStateOf(false) }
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

    fun refresh() {
        val current = p ?: return
        refreshing = true
        c.scope.launch {
            val r = runCatching { c.repository.refreshPodcast(current, markNew = current.subscribed) }
            refreshing = false
            actions.message(
                r.fold({ if (it.isEmpty()) "Up to date" else "${it.size} new episodes" }, { "Couldn't refresh: ${it.message}" })
            )
        }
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
                        refresh()
                    })
                    DropdownMenuItem(text = { Text("Mark all as played") }, onClick = {
                        menu = false
                        c.scope.launch { c.repository.markAllPlayed(podcastId) }
                    })
                    DropdownMenuItem(
                        text = { Text(if (p?.isPrivate == true) "Share podcast name" else "Share feed link") },
                        onClick = {
                            menu = false
                            p?.let { actions.share(it) }
                        },
                    )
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
                            if (p.isPrivate) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Lock, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        "Private feed",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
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
                    remember(p) { p.feedProblem(System.currentTimeMillis()) }?.let { problem ->
                        FeedProblemCard(problem, onRetry = { refresh() }, onChangeLink = { changeLink = true })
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
                    val recommended = remember(p.recommendations) { Recommendations.decode(p.recommendations).size }
                    if (recommended > 0) {
                        Spacer(Modifier.height(8.dp))
                        AssistChip(
                            onClick = { nav.navigate(Routes.recommended(p.id)) },
                            label = { Text("Podcasts they recommend · $recommended") },
                            leadingIcon = { Icon(Icons.Filled.Recommend, null, Modifier.size(18.dp)) },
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
        PodcastSettingsSheet(
            p,
            onDismiss = { settingsSheet = false },
            onChangeLink = {
                settingsSheet = false
                changeLink = true
            },
        )
    }
    if (changeLink && p != null) {
        ChangeLinkDialog(p, onDismiss = { changeLink = false })
    }
    if (confirmUnsubscribe && p != null) {
        AlertDialog(
            onDismissRequest = { confirmUnsubscribe = false },
            title = { Text("Unfollow ${p.title}?") },
            text = {
                val bookmarks by produceState(0, p.id) { value = c.db.bookmarkDao().forPodcast(p.id).size }
                Text(
                    "Its downloaded episodes will be removed from this phone" + when (bookmarks) {
                        0 -> "."
                        1 -> ", and so will your bookmark in it."
                        else -> ", and so will your $bookmarks bookmarks in it."
                    }
                )
            },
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
private fun PodcastSettingsSheet(p: PodcastEntity, onDismiss: () -> Unit, onChangeLink: () -> Unit) {
    val c = LocalContainer.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    fun save(update: PodcastEntity) {
        c.scope.launch { c.repository.updatePodcast(update) }
    }
    var speed by remember(p.id) { mutableFloatStateOf(p.playbackSpeed ?: settings.defaultSpeed) }
    val folders = rememberFolders()
    var chooseFolders by rememberSaveable { mutableStateOf(false) }
    if (chooseFolders && folders != null) PodcastFoldersDialog(p, folders) { chooseFolders = false }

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
            if (p.autoDownload) {
                val default = keepLabel(settings.keepDownloads)
                ChoicePref(
                    "Downloads to keep",
                    p.keepDownloads?.let { keepLabel(it) } ?: "Default ($default)",
                    listOf<Int?>(null) + KEEP_CHOICES,
                    p.keepDownloads,
                    label = { if (it == null) "Default ($default)" else keepLabel(it) },
                ) {
                    c.scope.launch {
                        c.repository.updatePodcast(p.copy(keepDownloads = it))
                        c.downloads.enforceLimits()
                    }
                }
            }
            ChoicePref(
                "Add new episodes to Up Next",
                autoQueueLabel(p.autoQueue),
                listOf(AutoQueue.OFF, AutoQueue.AT_END, AutoQueue.AT_TOP),
                p.autoQueue,
                label = { autoQueueLabel(it) },
            ) { save(p.copy(autoQueue = it)) }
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
            if (folders != null) {
                ListItem(
                    headlineContent = { Text("Folders") },
                    supportingContent = { Text(folders.filterValues { p.id in it }.keys.joinToString().ifEmpty { "None" }) },
                    modifier = Modifier.clickable { chooseFolders = true },
                )
            }
            SecondsStepper("Skip intro", "Start new episodes this far in", p.skipIntroSec) { save(p.copy(skipIntroSec = it)) }
            SecondsStepper("Skip outro", "Finish episodes this long before the end", p.skipOutroSec) { save(p.copy(skipOutroSec = it)) }
            ListItem(
                headlineContent = { Text("Private feed") },
                supportingContent = { Text("Its link is personal to you, so PodMax won't share it") },
                trailingContent = { Switch(checked = p.isPrivate, onCheckedChange = { save(p.copy(privateFeed = it)) }) },
            )
            ListItem(
                headlineContent = { Text("Change link or sign-in") },
                supportingContent = { Text("For a renewed membership or a feed that moved") },
                modifier = Modifier.clickable(onClick = onChangeLink),
            )
        }
    }
}

private fun autoQueueLabel(choice: Int) = when (choice) {
    AutoQueue.AT_END -> "At the end"
    AutoQueue.AT_TOP -> "At the top, to play next"
    else -> "Off"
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
