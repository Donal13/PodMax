package com.donnydon.podmax.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.data.db.BookmarkEntity
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.ScreenScaffold

@Composable
internal fun rememberBookmarks(episodeId: Long): List<BookmarkEntity> {
    val c = LocalContainer.current
    val flow = remember(episodeId) { c.db.bookmarkDao().observeForEpisode(episodeId) }
    val bookmarks by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    return bookmarks
}

/**
 * Adds a bookmark at [positionMs] and lists the others. Both are from when the listener opened this:
 * the player may have gone on to the next episode since.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookmarkSheet(episodeId: Long, positionMs: Long, onSeek: (Long) -> Unit, onDismiss: () -> Unit) {
    val actions = LocalActions.current
    val c = LocalContainer.current
    val flow = remember(episodeId) { c.db.episodeDao().observeItem(episodeId) }
    val item by flow.collectAsStateWithLifecycle(initialValue = null)
    val bookmarks = rememberBookmarks(episodeId)
    var note by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Bookmark at ${Format.clock(positionMs)}", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            NoteField(note) { note = it }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    actions.addBookmark(episodeId, positionMs, note)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save bookmark") }
            val i = item
            if (bookmarks.isNotEmpty() && i != null) {
                Spacer(Modifier.height(20.dp))
                Text("In this episode", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                BookmarkRows(i, bookmarks, onDelete = onDismiss) {
                    onSeek(it)
                    onDismiss()
                }
            }
        }
    }
}

/** The bookmarks of one episode. */
@Composable
internal fun BookmarkRows(item: EpisodeItem, bookmarks: List<BookmarkEntity>, onDelete: () -> Unit = {}, onPlay: (Long) -> Unit) {
    bookmarks.forEach { b ->
        Row(
            Modifier.fillMaxWidth().clickable { onPlay(b.positionMs) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                Format.clock(b.positionMs),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.width(72.dp),
            )
            Text(
                b.note.ifBlank { "No note" },
                style = MaterialTheme.typography.bodyMedium,
                color = if (b.note.isBlank()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(vertical = 8.dp),
            )
            BookmarkMenu(b, item.episode.title, item.podcastTitle, onDelete)
        }
    }
}

@Composable
private fun BookmarkMenu(b: BookmarkEntity, episodeTitle: String, podcastTitle: String, onDelete: () -> Unit = {}, more: (@Composable (close: () -> Unit) -> Unit)? = null) {
    val actions = LocalActions.current
    var open by remember { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreVert, "Bookmark options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(if (b.note.isBlank()) "Add note" else "Edit note") }, onClick = { open = false; editing = true })
            more?.invoke { open = false }
            DropdownMenuItem(text = { Text("Share") }, onClick = { open = false; actions.share(b, episodeTitle, podcastTitle) })
            DropdownMenuItem(text = { Text("Delete") }, onClick = {
                open = false
                actions.deleteBookmark(b)
                onDelete()
            })
        }
    }
    if (editing) {
        var note by rememberSaveable { mutableStateOf(b.note) }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Bookmark at ${Format.clock(b.positionMs)}") },
            text = { NoteField(note) { note = it } },
            confirmButton = { TextButton(onClick = { editing = false; actions.setBookmarkNote(b.id, note) }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun NoteField(note: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = note,
        onValueChange = onChange,
        label = { Text("Note (optional)") },
        maxLines = 5,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Every bookmark, the latest first. */
@Composable
fun BookmarksScreen() {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val flow = remember { c.db.bookmarkDao().observeAll() }
    val bookmarks by flow.collectAsStateWithLifecycle(initialValue = null)
    ScreenScaffold(title = "Bookmarks", showBack = true) { padding ->
        val list = bookmarks ?: return@ScreenScaffold
        if (list.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.Bookmark,
                title = "No bookmarks",
                message = "While listening, tap the bookmark button in the player to remember a moment, with a note if you like.",
                modifier = Modifier.padding(padding),
            )
            return@ScreenScaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize()) {
            items(list, key = { it.bookmark.id }) { item ->
                val b = item.bookmark
                Row(
                    Modifier.fillMaxWidth().clickable { actions.play(b.episodeId, b.positionMs) }.padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PodcastArt(item.artwork, 56.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        if (b.note.isNotBlank()) Text(b.note, style = MaterialTheme.typography.titleSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Text(
                            item.episodeTitle,
                            style = if (b.note.isBlank()) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${Format.clock(b.positionMs)} · ${item.podcastTitle}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BookmarkMenu(b, item.episodeTitle, item.podcastTitle) { close ->
                        DropdownMenuItem(text = { Text("Go to episode") }, onClick = { close(); actions.open(b.episodeId) })
                    }
                }
                HorizontalDivider(Modifier.padding(start = 84.dp))
            }
        }
    }
}
