package com.donnydon.podmax.ui.screens

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.donnydon.podmax.AppContainer
import com.donnydon.podmax.data.backup.BackupException
import com.donnydon.podmax.data.backup.BackupSummary
import com.donnydon.podmax.data.backup.Backups
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TAG = "Backup"

/** Returns a function that lets the listener choose where to save a backup, and saves it. */
@Composable
fun rememberBackup(): () -> Unit {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var includePrivate by rememberSaveable { mutableStateOf(false) }
    var askPrivate by remember { mutableStateOf(false) }
    // Not a gzip type: file pickers would add a second ending to the name.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        c.scope.launch {
            runCatching {
                // "t" clears a file that's being replaced.
                val output = withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri, "wt")!! }
                c.backups.create(output, includePrivate)
            }.onSuccess { actions.message("Backed up ${podcasts(it.followed)}") }
                .onFailure {
                    Log.w(TAG, "Backup failed", it)
                    actions.message("The backup couldn't be saved")
                }
        }
    }
    fun choosePlace(withPrivate: Boolean) {
        includePrivate = withPrivate
        launcher.launch("podmax-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.podmax")
    }
    if (askPrivate) {
        AlertDialog(
            onDismissRequest = { askPrivate = false },
            title = { Text("Include private podcasts?") },
            text = {
                Text(
                    "Their personal links and sign-ins are then saved in the backup, so they work again after restoring. " +
                        "Anyone who gets the file could listen on your account, so keep it to yourself.",
                )
            },
            confirmButton = { TextButton(onClick = { askPrivate = false; choosePlace(true) }) { Text("Include") } },
            dismissButton = { TextButton(onClick = { askPrivate = false; choosePlace(false) }) { Text("Leave out") } },
        )
    }
    return { scope.launch { if (c.backups.hasPrivateFeeds()) askPrivate = true else choosePlace(false) } }
}

/** Keeps a restore going when the screen is turned. */
class RestoreViewModel(private val container: AppContainer) : ViewModel() {
    sealed interface Step {
        data class Confirm(val backup: BackupSummary, val libraryIsEmpty: Boolean) : Step
        data class Working(val what: String) : Step
        data class OfferDownloads(val episodes: List<Backups.MissingDownload>) : Step
    }

    var step by mutableStateOf<Step?>(null)
        private set

    fun open(context: Context, uri: Uri, message: (String) -> Unit) {
        val resolver = context.applicationContext.contentResolver
        step = Step.Working("Reading backup…")
        viewModelScope.launch {
            step = try {
                val input = withContext(Dispatchers.IO) { resolver.openInputStream(uri)!! }
                val backup = input.use { container.backups.open(it) }
                Step.Confirm(backup, container.db.podcastDao().subscriptions().isEmpty())
            } catch (e: Exception) {
                Log.w(TAG, "Backup couldn't be read", e)
                message(if (e is BackupException) e.message!! else "That file couldn't be read.")
                null
            }
        }
    }

    fun restore(backup: BackupSummary, withSettings: Boolean, message: (String) -> Unit) {
        step = Step.Working("Restoring…")
        // Finishes even if the listener leaves the screen.
        val restoring = container.scope.async { container.backups.restore(withSettings) }
        viewModelScope.launch {
            step = try {
                val missing = restoring.await()
                message("Restored ${podcasts(backup.followed)}")
                container.scope.launch { runCatching { container.backups.loadFeeds() } }
                if (missing.isEmpty()) null else Step.OfferDownloads(missing)
            } catch (e: Exception) {
                Log.w(TAG, "Restore failed", e)
                message("The backup couldn't be restored. Nothing was changed.")
                null
            }
        }
    }

    fun download(episodes: List<Backups.MissingDownload>) {
        step = null
        container.scope.launch { container.backups.download(episodes) }
    }

    fun cancel() {
        if (step is Step.Confirm) container.backups.discard()
        step = null
    }
}

/** Returns a function that lets the listener pick a backup, shows what's in it and restores it. */
@Composable
fun rememberRestore(): () -> Unit {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val vm: RestoreViewModel = viewModel { RestoreViewModel(c) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) vm.open(context, uri) { actions.message(it) }
    }
    when (val step = vm.step) {
        null -> Unit
        is RestoreViewModel.Step.Working -> AlertDialog(
            onDismissRequest = {},
            confirmButton = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(Modifier.width(20.dp))
                    Text(step.what)
                }
            },
        )
        is RestoreViewModel.Step.Confirm -> ConfirmRestore(step, onCancel = { vm.cancel() }) { withSettings ->
            vm.restore(step.backup, withSettings) { actions.message(it) }
        }
        is RestoreViewModel.Step.OfferDownloads -> {
            val bytes = step.episodes.sumOf { it.bytes }
            AlertDialog(
                onDismissRequest = { vm.cancel() },
                title = { Text(if (step.episodes.size == 1) "Download 1 episode again?" else "Download ${step.episodes.size} episodes again?") },
                text = {
                    Text(
                        "Backups don't contain the audio. " +
                            (if (step.episodes.size == 1) "This episode was" else "These episodes were") +
                            " downloaded when the backup was made" +
                            if (bytes > 0) " (${Format.bytes(bytes)})." else ".",
                    )
                },
                confirmButton = { TextButton(onClick = { vm.download(step.episodes) }) { Text("Download") } },
                dismissButton = { TextButton(onClick = { vm.cancel() }) { Text("Not now") } },
            )
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}

@Composable
private fun ConfirmRestore(step: RestoreViewModel.Step.Confirm, onCancel: () -> Unit, onRestore: (withSettings: Boolean) -> Unit) {
    var withSettings by rememberSaveable { mutableStateOf(true) }
    val made = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(step.backup.createdAt))
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Restore this backup?") },
        text = {
            Column {
                Text("Made on $made, with ${podcasts(step.backup.followed)} and your progress, stars and history.")
                if (!step.libraryIsEmpty) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Everything on this phone stays. For episodes you've listened to in both, " +
                            "the most recent position counts.",
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(withSettings, role = Role.Checkbox) { withSettings = it }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = withSettings, onCheckedChange = null)
                    Text("Restore settings too", Modifier.padding(start = 12.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { onRestore(withSettings) }) { Text("Restore") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

private fun podcasts(count: Int) = if (count == 1) "1 podcast" else "$count podcasts"
