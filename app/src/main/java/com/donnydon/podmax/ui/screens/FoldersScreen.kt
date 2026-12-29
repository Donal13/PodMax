package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.data.db.FolderEntity
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.LocalNav
import com.donnydon.podmax.ui.Routes
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold
import kotlinx.coroutines.launch

/** Folder names with the podcasts in them, or null until they're loaded. */
@Composable
internal fun rememberFolders(): Map<String, List<Long>>? {
    val c = LocalContainer.current
    val flow = remember { c.db.folderDao().observeAll() }
    val entries: List<FolderEntity>? by flow.collectAsStateWithLifecycle(initialValue = null)
    return remember(entries) { entries?.groupBy({ it.name }, { it.podcastId }) }
}

@Composable
fun FoldersScreen() {
    val nav = LocalNav.current
    val folders = rememberFolders()
    ScreenScaffold(
        title = "Folders",
        showBack = true,
        actions = {
            IconButton(onClick = { nav.navigate(Routes.folder(null)) }) { Icon(Icons.Filled.Add, "New folder") }
        },
    ) { padding ->
        if (folders == null) return@ScreenScaffold
        if (folders.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.Folder,
                title = "No folders",
                message = "Group your podcasts, for example into News and Comedy. Folders then appear at the top of your library.",
                modifier = Modifier.padding(padding),
            ) {
                Button(onClick = { nav.navigate(Routes.folder(null)) }) { Text("New folder") }
            }
        } else {
            LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(folders.keys.toList(), key = { it }) { name ->
                    val count = folders.getValue(name).size
                    ListItem(
                        leadingContent = { Icon(Icons.Filled.Folder, null) },
                        headlineContent = { Text(name) },
                        supportingContent = { Text(if (count == 1) "1 podcast" else "$count podcasts") },
                        modifier = Modifier.clickable { nav.navigate(Routes.folder(name)) },
                    )
                }
            }
        }
    }
}

/** Names a folder and chooses what's in it. [name] is null for a new one. */
@Composable
fun FolderScreen(name: String?) {
    val c = LocalContainer.current
    val nav = LocalNav.current
    val folders = rememberFolders()
    val podcasts by remember { c.db.podcastDao().observeSubscriptions() }.collectAsStateWithLifecycle(initialValue = null)
    var newName by rememberSaveable { mutableStateOf(name.orEmpty()) }
    // Null until the listener changes something.
    var changed by rememberSaveable { mutableStateOf<List<Long>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val chosen = changed ?: folders?.get(name).orEmpty()
    val trimmed = newName.trim()
    val taken = folders.orEmpty().keys.any { it != name && it.equals(trimmed, ignoreCase = true) }

    ScreenScaffold(
        title = if (name == null) "New folder" else "Edit folder",
        showBack = true,
        actions = {
            if (name != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete folder") }
            TextButton(
                onClick = {
                    c.scope.launch { c.db.folderDao().save(name, trimmed, chosen) }
                    nav.popBackStack()
                },
                enabled = folders != null && trimmed.isNotEmpty() && !taken && chosen.isNotEmpty(),
            ) { Text("Save") }
        },
    ) { padding ->
        val list = podcasts ?: return@ScreenScaffold
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            item(key = "name") {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = taken,
                    supportingText = {
                        Text(if (taken) "You already have a folder with that name" else "Choose the podcasts below. A podcast can be in several folders.")
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            items(list.sortedBy { it.podcast.title.lowercase() }, key = { it.podcast.id }) { (podcast) ->
                val on = podcast.id in chosen
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(on, role = Role.Checkbox) { changed = if (it) chosen + podcast.id else chosen - podcast.id }
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PodcastArt(podcast.artworkUrl, 44.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        podcast.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp).size(24.dp))
                }
            }
        }
    }

    if (confirmDelete && name != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete the folder $name?") },
            text = { Text("Its podcasts stay in your library.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    c.scope.launch { c.db.folderDao().delete(name) }
                    nav.popBackStack()
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

/** Chooses the folders one podcast is in. */
@Composable
internal fun PodcastFoldersDialog(podcast: PodcastEntity, folders: Map<String, List<Long>>, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    var chosen by rememberSaveable { mutableStateOf(folders.filterValues { podcast.id in it }.keys.toList()) }
    var newName by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Folders") },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                folders.keys.forEach { name ->
                    val on = name in chosen
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + name else chosen - name }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = on, onCheckedChange = null)
                        Text(name, Modifier.padding(start = 12.dp))
                    }
                }
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New folder") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val typed = newName.trim()
                val names = chosen + listOfNotNull(
                    // Typing the name of a folder that's there means that one.
                    folders.keys.firstOrNull { it.equals(typed, ignoreCase = true) } ?: typed.ifEmpty { null },
                )
                c.scope.launch { c.db.folderDao().setForPodcast(podcast.id, names.distinct()) }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
