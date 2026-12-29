package com.donnydon.podmax.ui.screens

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.donnydon.podmax.data.Chapter
import com.donnydon.podmax.data.Chapters
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.playback.SleepState
import com.donnydon.podmax.ui.Format
import com.donnydon.podmax.ui.LocalActions
import com.donnydon.podmax.ui.LocalContainer
import com.donnydon.podmax.ui.LocalNav
import com.donnydon.podmax.ui.Routes
import com.donnydon.podmax.ui.components.EmptyState
import com.donnydon.podmax.ui.components.PodcastArt
import com.donnydon.podmax.ui.components.skipBackIcon
import com.donnydon.podmax.ui.components.skipForwardIcon
import com.donnydon.podmax.ui.navigateToTab
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen() {
    val c = LocalContainer.current
    val nav = LocalNav.current
    val actions = LocalActions.current
    val context = LocalContext.current
    val player by c.player.state.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val nowPlaying by c.nowPlaying.state.collectAsStateWithLifecycle()
    val sleep by c.sleepTimer.state.collectAsStateWithLifecycle()
    val episodeId = if (player.episodeId > 0) player.episodeId else settings.lastEpisodeId
    val itemFlow = remember(episodeId) { c.db.episodeDao().observeItem(episodeId) }
    val item by itemFlow.collectAsStateWithLifecycle(initialValue = null)

    var showSpeed by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    var bookmarkAt by rememberSaveable { mutableStateOf<Long?>(null) }
    var bookmarkIn by rememberSaveable { mutableStateOf(0L) }
    var menu by remember { mutableStateOf(false) }

    val surface = MaterialTheme.colorScheme.surface
    var accent by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(item?.artwork) { accent = item?.artwork?.let { loadAccent(context, it) } }
    val top by animateColorAsState(
        (accent ?: MaterialTheme.colorScheme.primaryContainer).copy(alpha = 0.55f).compositeOver(surface),
        animationSpec = tween(600),
        label = "accent",
    )

    var fetchedChapters by remember(episodeId) { mutableStateOf<List<Chapter>>(emptyList()) }
    LaunchedEffect(item?.episode?.chaptersUrl) {
        item?.episode?.chaptersUrl?.let { fetchedChapters = Chapters.fetchJson(it) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(top, surface)))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        val i = item
        if (episodeId <= 0 || i == null) {
            if (episodeId <= 0) {
                EmptyState(
                    icon = Icons.Filled.PlayArrow,
                    title = "Nothing playing",
                    message = "Pick an episode to start listening.",
                )
            }
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Filled.KeyboardArrowDown, "Close") }
            return@Box
        }
        val e = i.episode
        val loaded = player.episodeId == e.id
        val position = if (loaded) player.positionMs else e.positionMs
        val duration = if (loaded && player.durationMs > 0) player.durationMs else e.durationMs
        val playing = loaded && player.playWhenReady
        val speed = if (loaded) player.speed else (settings.defaultSpeed)
        val chapters = if (nowPlaying.episodeId == e.id && nowPlaying.chapters.isNotEmpty()) nowPlaying.chapters else fetchedChapters
        val chapterIndex = Chapters.indexAt(chapters, position)
        val chapter = chapters.getOrNull(chapterIndex)

        fun seek(target: Long) {
            val t = target.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
            if (loaded) c.player.seekTo(t) else c.player.play(e.id, t)
        }

        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.Filled.KeyboardArrowDown, "Close player") }
                Text(
                    "Now playing",
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Episode details") }, onClick = { menu = false; nav.navigate(Routes.episode(e.id)) })
                        DropdownMenuItem(text = { Text("Go to podcast") }, onClick = { menu = false; nav.navigate(Routes.podcast(e.podcastId)) })
                        DropdownMenuItem(text = { Text("Mark as played") }, onClick = {
                            menu = false
                            // Seeking to the end finishes the episode normally (and moves on to Up Next).
                            if (loaded && duration > 0) c.player.seekTo(duration) else actions.setPlayed(e.id, true)
                        })
                        DropdownMenuItem(text = { Text("Share") }, onClick = { menu = false; actions.share(i) })
                    }
                }
            }

            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val side = minOf(maxWidth, maxHeight)
                PodcastArt(
                    chapter?.imageUrl ?: i.artwork,
                    side,
                    Modifier.shadow(16.dp, RoundedCornerShape(24.dp)),
                    corner = 24.dp,
                )
            }

            Column(Modifier.padding(horizontal = 24.dp)) {
                Text(
                    e.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { nav.navigate(Routes.episode(e.id)) },
                )
                Text(
                    i.podcastTitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable { nav.navigate(Routes.podcast(e.podcastId)) },
                )
                if (chapter != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            // Back to the start of this chapter, or the previous one if we're near its start.
                            val target = if (position - chapter.startMs > 3_000 || chapterIndex == 0) chapter.startMs
                            else chapters[chapterIndex - 1].startMs
                            seek(target)
                        }) { Icon(Icons.Filled.SkipPrevious, "Previous chapter") }
                        Text(
                            chapter.title,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f).clickable { showChapters = true },
                        )
                        IconButton(
                            onClick = { chapters.getOrNull(chapterIndex + 1)?.let { seek(it.startMs) } },
                            enabled = chapterIndex < chapters.lastIndex,
                        ) { Icon(Icons.Filled.SkipNext, "Next chapter") }
                    }
                } else {
                    Spacer(Modifier.height(12.dp))
                }

                var dragging by remember { mutableStateOf<Float?>(null) }
                val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
                Slider(
                    value = dragging ?: fraction,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { if (duration > 0) seek((it * duration).toLong()) }
                        dragging = null
                    },
                    enabled = duration > 0,
                )
                val shownPosition = dragging?.let { (it * duration).toLong() } ?: position
                Row(Modifier.fillMaxWidth()) {
                    Text(Format.clock(shownPosition), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.weight(1f))
                    if (speed != 1f && duration > 0) {
                        Text(
                            "${Format.short(((duration - shownPosition) / speed).toLong())} left at ${Format.speed(speed)}   ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        if (duration > 0) "-" + Format.clock(duration - shownPosition) else "--:--",
                        style = MaterialTheme.typography.labelMedium,
                    )
                }

                player.error?.takeIf { loaded }?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { if (loaded) c.player.skipBack() else seek(position - settings.skipBackSec * 1000L) },
                        modifier = Modifier.size(64.dp),
                    ) {
                        Icon(skipBackIcon(settings.skipBackSec), "Back ${settings.skipBackSec} seconds", Modifier.size(40.dp))
                    }
                    FilledIconButton(
                        onClick = { if (loaded) c.player.playPause() else c.player.play(e.id) },
                        modifier = Modifier.size(84.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(),
                    ) {
                        if (loaded && player.isBuffering && player.playWhenReady) {
                            CircularProgressIndicator(
                                Modifier.size(36.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 3.dp,
                            )
                        } else {
                            Icon(
                                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                if (playing) "Pause" else "Play",
                                Modifier.size(48.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = { if (loaded) c.player.skipForward() else seek(position + settings.skipForwardSec * 1000L) },
                        modifier = Modifier.size(64.dp),
                    ) {
                        Icon(skipForwardIcon(settings.skipForwardSec), "Forward ${settings.skipForwardSec} seconds", Modifier.size(40.dp))
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { showSpeed = true }) {
                        Text(Format.speed(speed), style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = { showSleep = true }) {
                        Icon(
                            if (sleep == SleepState.Off) Icons.Outlined.Bedtime else Icons.Filled.Bedtime,
                            "Sleep timer",
                        )
                        when (val s = sleep) {
                            is SleepState.Countdown -> Text(" " + Format.clock(s.remainingMs))
                            SleepState.EndOfEpisode -> Text(" End")
                            SleepState.Off -> Unit
                        }
                    }
                    if (settings.bookmarkButton) {
                        IconButton(onClick = { bookmarkIn = e.id; bookmarkAt = position }) { Icon(Icons.Filled.BookmarkAdd, "Bookmark") }
                    }
                    IconButton(onClick = { showChapters = true }, enabled = chapters.isNotEmpty()) {
                        Icon(Icons.Filled.FormatListBulleted, "Chapters")
                    }
                    IconButton(onClick = {
                        nav.popBackStack()
                        (nav as NavHostController).navigateToTab(Routes.QUEUE)
                    }) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, "Up Next")
                    }
                }
            }
        }

        if (showSpeed) SpeedSheet(i, speed, onDismiss = { showSpeed = false })
        bookmarkAt?.let { at -> BookmarkSheet(bookmarkIn, at, onSeek = { c.player.play(bookmarkIn, it) }, onDismiss = { bookmarkAt = null }) }
        if (showSleep) SleepSheet(sleep, onDismiss = { showSleep = false })
        if (showChapters && chapters.isNotEmpty()) {
            ModalBottomSheet(onDismissRequest = { showChapters = false }) {
                Text(
                    "Chapters",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                LazyColumn(Modifier.padding(bottom = 24.dp)) {
                    itemsIndexed(chapters) { index, ch ->
                        ListItem(
                            headlineContent = {
                                Text(
                                    ch.title,
                                    fontWeight = if (index == chapterIndex) FontWeight.Bold else FontWeight.Normal,
                                    color = if (index == chapterIndex) MaterialTheme.colorScheme.primary else Color.Unspecified,
                                )
                            },
                            leadingContent = { Text(Format.clock(ch.startMs), style = MaterialTheme.typography.labelLarge) },
                            modifier = Modifier.clickable {
                                seek(ch.startMs)
                                showChapters = false
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SpeedSheet(item: EpisodeItem, current: Float, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val podcastFlow = remember(item.episode.podcastId) { c.db.podcastDao().observe(item.episode.podcastId) }
    val podcast by podcastFlow.collectAsStateWithLifecycle(initialValue = null)
    var speed by remember { mutableFloatStateOf(current) }
    val perPodcast = podcast?.playbackSpeed != null

    fun apply(value: Float) {
        speed = value
        c.player.setSpeed(value)
        c.scope.launch {
            val p = c.db.podcastDao().get(item.episode.podcastId)
            if (p?.playbackSpeed != null) c.repository.updatePodcast(p.copy(playbackSpeed = value))
            else c.settings.setDefaultSpeed(value)
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Playback speed", style = MaterialTheme.typography.titleMedium)
            Text(
                Format.speed(speed),
                style = MaterialTheme.typography.displaySmall,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { apply(((speed - 0.05f).coerceAtLeast(0.5f) * 20).roundToInt() / 20f) }) { Text("−") }
                Slider(
                    value = speed,
                    onValueChange = { speed = (it * 20).roundToInt() / 20f },
                    onValueChangeFinished = { apply(speed) },
                    valueRange = 0.5f..3f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                OutlinedButton(onClick = { apply(((speed + 0.05f).coerceAtMost(3f) * 20).roundToInt() / 20f) }) { Text("+") }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.8f, 1.0f, 1.2f, 1.5f, 1.8f, 2.0f, 2.5f, 3.0f).forEach { preset ->
                    FilterChip(
                        selected = kotlin.math.abs(speed - preset) < 0.01f,
                        onClick = { apply(preset) },
                        label = { Text(Format.speed(preset)) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            SheetSwitch(
                "Only for this podcast",
                if (perPodcast) "Other podcasts use ${Format.speed(settings.defaultSpeed)}" else "Speed applies to all podcasts",
                perPodcast,
            ) { on ->
                c.scope.launch {
                    val p = c.db.podcastDao().get(item.episode.podcastId) ?: return@launch
                    c.repository.updatePodcast(p.copy(playbackSpeed = if (on) speed else null))
                    if (!on) c.settings.setDefaultSpeed(speed)
                }
            }
            SheetSwitch("Skip silence", "Shortens pauses in speech", settings.skipSilence) {
                c.scope.launch { c.settings.setSkipSilence(it) }
            }
            SheetSwitch("Volume boost", "Makes quiet voices louder", settings.volumeBoost) {
                c.scope.launch { c.settings.setVolumeBoost(it) }
            }
        }
    }
}

@Composable
private fun SheetSwitch(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SleepSheet(state: SleepState, onDismiss: () -> Unit) {
    val c = LocalContainer.current
    val timer = c.sleepTimer
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Sleep timer", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            when (state) {
                is SleepState.Countdown -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(Format.clock(state.remainingMs), style = MaterialTheme.typography.displaySmall)
                            Text("of listening left, then playback fades out", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { timer.extend(5) }) { Text("+5 min") }
                                FilledTonalButton(onClick = { timer.extend(15) }) { Text("+15 min") }
                                TextButton(onClick = { timer.cancel() }) { Text("Turn off") }
                            }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                SleepState.EndOfEpisode -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Stopping at the end of this episode", Modifier.weight(1f))
                            TextButton(onClick = { timer.cancel() }) { Text("Turn off") }
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
                SleepState.Off -> Unit
            }
            Text(
                "Stop playing after",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15, 20, 30, 45, 60, 90).forEach { minutes ->
                    FilledTonalButton(onClick = {
                        timer.start(minutes)
                        c.scope.launch { c.settings.setSleepMinutes(minutes) }
                        onDismiss()
                    }) { Text(if (minutes < 60) "$minutes min" else "${minutes / 60}h" + if (minutes % 60 > 0) " ${minutes % 60}m" else "") }
                }
                FilledTonalButton(onClick = {
                    timer.startEndOfEpisode()
                    onDismiss()
                }) { Text("End of episode") }
            }
            Text(
                "The timer counts only while audio is playing.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
    }
}

private suspend fun loadAccent(context: Context, url: String): Color? = withContext(Dispatchers.Default) {
    runCatching {
        val request = ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build()
        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()
            ?: return@runCatching null
        val palette = Palette.from(bitmap).generate()
        (palette.vibrantSwatch ?: palette.dominantSwatch ?: palette.mutedSwatch)?.rgb?.let { Color(it) }
    }.getOrNull()
}
