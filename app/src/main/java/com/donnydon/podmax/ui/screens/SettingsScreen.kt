package com.donnydon.podmax.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.donnydon.podmax.BuildConfig
import com.donnydon.podmax.data.settings.ThemeMode
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.components.ScreenScaffold
import com.donnydon.podmax.ui.components.SectionHeader
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen() {
    val c = LocalContainer.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val s by c.settings.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val repo = c.settings
    val importOpml = rememberOpmlImport()
    val backUp = rememberBackup()
    val restore = rememberRestore()
    var exportPrivate by rememberSaveable { mutableStateOf(false) }
    var askExportPrivate by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/x-opml")) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        c.scope.launch {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")!!.use { c.repository.exportOpml(it, exportPrivate) }
            }.onSuccess { actions.message("Subscriptions exported") }
                .onFailure { actions.message("Export failed") }
        }
    }
    fun export(includePrivate: Boolean) {
        exportPrivate = includePrivate
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        exportLauncher.launch("podmax-subscriptions-$date.opml")
    }
    var confirmResetStats by remember { mutableStateOf(false) }

    ScreenScaffold(title = "Settings", showBack = true) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())) {
            SectionHeader("Playback")
            ChoicePref(
                "Skip back", "${s.skipBackSec} seconds", listOf(5, 10, 15, 30, 45, 60), s.skipBackSec,
                label = { "$it seconds" },
            ) { scope.launch { repo.setSkipBack(it) } }
            ChoicePref(
                "Skip forward", "${s.skipForwardSec} seconds", listOf(10, 15, 30, 45, 60, 90), s.skipForwardSec,
                label = { "$it seconds" },
            ) { scope.launch { repo.setSkipForward(it) } }
            ChoicePref(
                "Default speed", Format.speed(s.defaultSpeed),
                listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f, 1.3f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f), s.defaultSpeed,
                label = { Format.speed(it) },
            ) { scope.launch { repo.setDefaultSpeed(it) } }
            ChoicePref(
                "Rewind after a long pause",
                if (s.rewindSec == 0) "Off" else "${s.rewindSec} seconds, when you resume after 5 minutes or more",
                listOf(0, 5, 10, 15, 30),
                s.rewindSec,
                label = { if (it == 0) "Off" else "$it seconds" },
            ) { scope.launch { repo.setRewindSec(it) } }
            SwitchPref("Skip silence", "Shortens pauses in speech", s.skipSilence) { scope.launch { repo.setSkipSilence(it) } }
            SwitchPref("Volume boost", "Makes quiet voices louder", s.volumeBoost) { scope.launch { repo.setVolumeBoost(it) } }
            SwitchPref(
                "Continuous playback",
                "When an episode ends, play the next one in Up Next",
                s.continuousPlayback,
            ) { scope.launch { repo.setContinuousPlayback(it) } }
            SwitchPref("Bookmark button", "Show it in the player", s.bookmarkButton) { scope.launch { repo.setBookmarkButton(it) } }

            SectionHeader("New episodes")
            ChoicePref(
                "Check for new episodes",
                refreshLabel(s.refreshIntervalHours),
                listOf(0, 1, 3, 6, 12, 24),
                s.refreshIntervalHours,
                label = { refreshLabel(it) },
            ) { scope.launch { repo.setRefreshIntervalHours(it) } }
            SwitchPref("Notifications", "Tell me when podcasts I follow publish episodes", s.notifyNewEpisodes) {
                scope.launch { repo.setNotifyNewEpisodes(it) }
            }

            ActionPref(
                "Stop adding episodes to Up Next",
                "You can have a podcast add its new episodes by itself, in that podcast's settings. This turns it off for all of them.",
            ) {
                c.scope.launch {
                    c.db.podcastDao().clearAutoQueue()
                    actions.message("New episodes are no longer added to Up Next")
                }
            }

            SectionHeader("Downloads")
            SwitchPref("Wi-Fi only", "Don't use mobile data for downloads", s.wifiOnlyDownloads) {
                scope.launch { repo.setWifiOnly(it) }
            }
            SwitchPref(
                "Remove played downloads",
                "Delete the file once an episode is finished. Starred episodes stay.",
                s.autoDeletePlayed,
            ) {
                scope.launch { repo.setAutoDeletePlayed(it) }
            }
            ChoicePref(
                "Keep per podcast",
                keepLabel(s.keepDownloads) + (if (s.keepDownloads > 0) ". Older automatic downloads are removed." else ".") +
                    " You can choose differently in a podcast's settings.",
                KEEP_CHOICES,
                s.keepDownloads,
                label = { keepLabel(it) },
            ) { c.scope.launch { repo.setKeepDownloads(it); c.downloads.enforceLimits() } }
            ChoicePref(
                "Storage limit",
                storageLabel(s.storageCapGb) +
                    if (s.storageCapGb > 0) ". When it's full, played and then the oldest automatic downloads make room." else "",
                listOf(0, 1, 2, 5, 10, 20, 50),
                s.storageCapGb,
                label = { storageLabel(it) },
            ) { c.scope.launch { repo.setStorageCapGb(it); c.downloads.enforceLimits() } }
            Text(
                "These limits never remove episodes you downloaded, starred, started or added to Up Next yourself.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            ActionPref("Download new episodes of every podcast", "Turns on automatic downloads for all you follow") {
                c.scope.launch {
                    c.db.podcastDao().subscriptions().forEach { c.repository.updatePodcast(it.copy(autoDownload = true)) }
                    actions.message("Automatic downloads on for all podcasts")
                }
            }
            ActionPref("Stop all automatic downloads", "Turns automatic downloads off for every podcast") {
                c.scope.launch {
                    c.db.podcastDao().subscriptions().forEach { c.repository.updatePodcast(it.copy(autoDownload = false)) }
                    actions.message("Automatic downloads off for all podcasts")
                }
            }

            SectionHeader("Appearance")
            ChoicePref(
                "Theme",
                themeLabel(s.themeMode),
                ThemeMode.entries.toList(),
                s.themeMode,
                label = { themeLabel(it) },
            ) { scope.launch { repo.setThemeMode(it) } }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                SwitchPref("Colours from wallpaper", "Use your phone's Material You colours", s.dynamicColor) {
                    scope.launch { repo.setDynamicColor(it) }
                }
            }

            SectionHeader("Backup")
            ActionPref(
                "Back up",
                "Save your podcasts, positions, stars, bookmarks, history, Up Next and settings to a file. Downloaded audio isn't included.",
                backUp,
            )
            ActionPref("Restore a backup", "On a new phone, or to get back what's missing", restore)

            SectionHeader("Subscriptions")
            ActionPref("Import from OPML", "Bring your podcasts over from another app", importOpml)
            ActionPref("Export to OPML", "Save a file listing every podcast you follow") {
                scope.launch { if (c.repository.hasPrivateFeeds()) askExportPrivate = true else export(false) }
            }

            SectionHeader("Listening stats")
            ListItem(
                headlineContent = { Text("Time listened") },
                supportingContent = { Text(Format.hoursMinutes(s.listenedMs)) },
            )
            ListItem(
                headlineContent = { Text("Time saved") },
                supportingContent = { Text(Format.hoursMinutes(s.savedMs) + " by speed and skip silence") },
            )
            ActionPref("Reset stats", null) { confirmResetStats = true }

            SectionHeader("Privacy")
            SwitchPref(
                "Skip tracking redirects",
                "Many podcasts send each play and download through analytics services (Podtrac, " +
                    "Spotify, Chartable…) that record your IP address. Go straight to the audio file " +
                    "instead. Turn off if an episode won't play.",
                s.skipTrackingRedirects,
            ) { scope.launch { repo.setSkipTrackingRedirects(it) } }
            Text(
                "PodMax has no accounts, no ads, no analytics and no crash reporting. Your library, " +
                    "history and stats never leave this phone, unless you save a backup elsewhere yourself. Nothing is " +
                    "included in cloud backups.\n\n" +
                    "The app only connects to: the podcast feeds and audio hosts you choose, and Apple's " +
                    "public directory when you search or browse charts, which gets your search words, the category " +
                    "and the country. Podcast hosts can see your IP address when you stream or download, like any website.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            ListItem(
                headlineContent = { Text("PodMax") },
                supportingContent = { Text("Version ${BuildConfig.VERSION_NAME}") },
            )
        }
    }

    if (askExportPrivate) {
        AlertDialog(
            onDismissRequest = { askExportPrivate = false },
            title = { Text("Include private podcasts?") },
            text = {
                Text(
                    "You follow podcasts with a personal link, such as from Patreon. Anyone who gets a file with " +
                        "those links can listen on your account. Include them only if you keep the file to yourself.",
                )
            },
            confirmButton = {
                TextButton(onClick = { askExportPrivate = false; export(false) }) { Text("Leave out") }
            },
            dismissButton = {
                TextButton(onClick = { askExportPrivate = false; export(true) }) { Text("Include") }
            },
        )
    }

    if (confirmResetStats) {
        AlertDialog(
            onDismissRequest = { confirmResetStats = false },
            title = { Text("Reset listening stats?") },
            confirmButton = {
                TextButton(onClick = {
                    confirmResetStats = false
                    scope.launch { repo.resetStats() }
                }) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { confirmResetStats = false }) { Text("Cancel") } },
        )
    }
}

private fun refreshLabel(hours: Int) = when (hours) {
    0 -> "Only when I refresh"
    1 -> "Every hour"
    24 -> "Once a day"
    else -> "Every $hours hours"
}

internal val KEEP_CHOICES = listOf(0, 1, 3, 5, 10)

internal fun keepLabel(count: Int) = when (count) {
    0 -> "All episodes"
    1 -> "Latest episode"
    else -> "Latest $count episodes"
}

private fun storageLabel(gb: Int) = if (gb == 0) "No limit" else "$gb GB"

private fun themeLabel(mode: ThemeMode) = when (mode) {
    ThemeMode.SYSTEM -> "Follow system"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

@Composable
private fun SwitchPref(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
        modifier = Modifier.clickable { onChange(!checked) },
    )
}

@Composable
private fun ActionPref(title: String, summary: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = summary?.let { { Text(it) } },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
internal fun <T> ChoicePref(
    title: String,
    summary: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        modifier = Modifier.clickable { open = true },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { option ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = option == selected, onClick = {
                                    open = false
                                    onSelect(option)
                                })
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = option == selected, onClick = null)
                            Text(label(option), modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
        )
    }
}
