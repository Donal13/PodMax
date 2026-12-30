package com.donnydon.podmax.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.donnydon.podmax.PodMaxApp
import com.donnydon.podmax.R
import com.donnydon.podmax.data.db.EpisodeItem
import com.donnydon.podmax.ui.Format
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withTimeoutOrNull

class PlayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PlayerWidget()
}

/** Now-playing widget on top of the cover art: from a single play button up to a card with everything. */
class PlayerWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as PodMaxApp).container
        val dao = container.db.episodeDao()
        // Read before drawing anything, or the widget would flash empty at every update.
        val firstSettings = container.settings.current()
        val firstId = container.nowPlaying.state.value.episodeId.takeIf { it > 0 } ?: firstSettings.lastEpisodeId
        val firstLoaded = if (firstId > 0) dao.item(firstId) else null
        val firstQueue = dao.queue()
        val firstCover = withTimeoutOrNull(COVER_WAIT_MS) {
            WidgetCover.load(context, (firstLoaded ?: firstQueue.firstOrNull())?.artwork)
        }
        provideContent {
            val nowPlaying by container.nowPlaying.state.collectAsState()
            val settings by container.settings.settings.collectAsState()
            val episodeId = nowPlaying.episodeId.takeIf { it > 0 } ?: settings.lastEpisodeId
            val loaded by remember(episodeId) {
                if (episodeId > 0) dao.observeItem(episodeId) else flowOf(null)
            }.collectAsState(firstLoaded)
            val queue by remember { dao.observeQueue() }.collectAsState(firstQueue)
            val item = loaded ?: queue.firstOrNull()
            val cover by produceState(firstCover, item?.artwork) {
                if (value?.url != item?.artwork) value = WidgetCover.load(context, item?.artwork)
            }
            val isCurrent = item != null && item.id == nowPlaying.episodeId && nowPlaying.serviceAlive
            GlanceTheme {
                PlayerWidgetContent(
                    PlayerWidgetState(
                        item = item,
                        cover = cover,
                        isPlaying = isCurrent && nowPlaying.isPlaying,
                        positionMs = if (isCurrent) nowPlaying.positionMs else item?.episode?.positionMs ?: 0,
                        durationMs = nowPlaying.durationMs.takeIf { isCurrent && it > 0 } ?: item?.episode?.durationMs ?: 0,
                        isSuggestion = loaded == null,
                        next = queue.firstOrNull { it.id != item?.id },
                        skipBackSec = settings.skipBackSec,
                        skipForwardSec = settings.skipForwardSec,
                    )
                )
            }
        }
    }

    private companion object {
        /** A cover that has to be downloaded appears later; the controls don't wait for it. */
        const val COVER_WAIT_MS = 2_000L
    }
}

private class PlayerWidgetState(
    val item: EpisodeItem?,
    val cover: WidgetCover?,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    /** Nothing was being played: [item] is the first of Up Next. */
    val isSuggestion: Boolean,
    val next: EpisodeItem?,
    val skipBackSec: Int,
    val skipForwardSec: Int,
) {
    val canSkip get() = item != null && !isSuggestion
    val progress get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shade get() = cover?.shade ?: WidgetCover.NO_COVER_SHADE
}

/** How the widget is laid out at a size in dp. Everything but [BUTTON] has all the controls. */
internal enum class PlayerWidgetLayout {
    /** The cover with a play button on it. */
    BUTTON,

    /** Text with the controls next to it. */
    ROW,

    /** Text with the controls below it: one row high, but on a home screen with tall rows. */
    STACK,

    /** The cover in full view, with the text and controls at the bottom. */
    CARD;

    companion object {
        fun of(width: Float, height: Float): PlayerWidgetLayout = when {
            width < 132 -> BUTTON
            height >= 130 -> CARD
            height >= 88 && width < 300 -> STACK
            else -> ROW
        }
    }
}

@Composable
private fun PlayerWidgetContent(state: PlayerWidgetState) {
    val context = LocalContext.current
    val size = LocalSize.current
    val layout = PlayerWidgetLayout.of(size.width.value, size.height.value)
    val open = if (state.item != null) WidgetCommands.openPlayerIntent(context) else WidgetCommands.openAppIntent(context)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(20.dp)
            .background(ColorProvider(state.shade))
            .clickable(actionStartActivity(open)),
    ) {
        CoverBackground(state, layout)
        when (layout) {
            PlayerWidgetLayout.BUTTON -> ButtonLayout(state)
            PlayerWidgetLayout.ROW -> RowLayout(state, size.width, size.height)
            PlayerWidgetLayout.STACK -> StackLayout(state, size.height)
            PlayerWidgetLayout.CARD -> CardLayout(state, size.width, size.height)
        }
    }
}

/** The cover, darkened just enough (more for a bright one) to read white text on it. */
@Composable
private fun CoverBackground(state: PlayerWidgetState, layout: PlayerWidgetLayout) {
    val cover = state.cover
    if (cover == null) {
        Box(GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_no_cover))) {}
        if (layout == PlayerWidgetLayout.CARD || layout == PlayerWidgetLayout.BUTTON && state.item == null) {
            Box(modifier = GlanceModifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.TopCenter) {
                Icon(R.drawable.ic_widget_podcast, 32.dp, Color.White)
            }
        }
        return
    }
    val small = layout == PlayerWidgetLayout.ROW || layout == PlayerWidgetLayout.STACK
    Image(
        provider = ImageProvider(if (small) cover.blurred else cover.bitmap),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = GlanceModifier.fillMaxSize(),
    )
    val dim = when (layout) {
        PlayerWidgetLayout.BUTTON -> 0f
        PlayerWidgetLayout.CARD -> 0.15f * cover.brightness
        else -> 0.4f + 0.36f * cover.brightness
    }
    if (dim > 0f) Box(GlanceModifier.fillMaxSize().background(ColorProvider(cover.shade.copy(alpha = dim)))) {}
    if (layout == PlayerWidgetLayout.CARD) {
        Image(
            provider = ImageProvider(R.drawable.widget_cover_fade),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            colorFilter = ColorFilter.tint(ColorProvider(cover.shade)),
            modifier = GlanceModifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ButtonLayout(state: PlayerWidgetState) {
    if (state.item == null) return
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) { PlayButton(state, 44.dp) }
}

@Composable
private fun RowLayout(state: PlayerWidgetState, width: Dp, height: Dp) {
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Row(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (width >= 200.dp || state.item == null) {
                // With little room, the whole title is worth more than the podcast's name.
                val narrow = width < 270.dp && state.item != null
                Column(GlanceModifier.defaultWeight().padding(start = 8.dp, end = 4.dp)) {
                    Title(state, if (narrow) 13.sp else 14.sp, maxLines = if (narrow || height >= 72.dp) 2 else 1)
                    if (!narrow) Details(state, withTimeLeft = width >= 320.dp)
                }
            }
            Controls(state, buttonSize = 40.dp, playSize = 42.dp)
        }
        ProgressLine(state, height)
    }
}

@Composable
private fun StackLayout(state: PlayerWidgetState, height: Dp) {
    Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Column(
            modifier = GlanceModifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Title(state, 14.sp, maxLines = 1, align = TextAlign.Center)
            if (height >= 100.dp || state.item == null) Details(state, withTimeLeft = false, align = TextAlign.Center)
            if (state.item != null) {
                Spacer(GlanceModifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Controls(state, buttonSize = 44.dp, playSize = 42.dp, gap = 8.dp)
                }
            }
        }
        ProgressLine(state, height)
    }
}

@Composable
private fun CardLayout(state: PlayerWidgetState, width: Dp, height: Dp) {
    val context = LocalContext.current
    val item = state.item
    val wide = width >= 260.dp
    val timeLeft = timeLeft(context, state)
    Column(
        modifier = GlanceModifier.fillMaxSize().padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Title(state, if (wide) 16.sp else 14.sp, maxLines = if (height >= 165.dp) 2 else 1)
        Details(state, withTimeLeft = !wide, withDate = wide)
        if (item == null) {
            Spacer(GlanceModifier.height(8.dp))
            return@Column
        }
        Spacer(GlanceModifier.height(8.dp))
        LinearProgressIndicator(
            progress = state.progress,
            modifier = GlanceModifier.fillMaxWidth().height(4.dp),
            color = ColorProvider(Color.White),
            backgroundColor = ColorProvider(TRACK),
        )
        Spacer(GlanceModifier.height(4.dp))
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (wide) {
                val played = if (state.positionMs > 0) Format.short(state.positionMs) else ""
                SmallText(played, GlanceModifier.defaultWeight())
            }
            Controls(state, buttonSize = 48.dp, playSize = 46.dp, gap = if (wide) 10.dp else 2.dp)
            if (wide) SmallText(timeLeft, GlanceModifier.defaultWeight(), TextAlign.End)
        }
        if (height >= 230.dp && state.next != null && !state.isSuggestion) {
            Spacer(GlanceModifier.height(4.dp))
            SmallText(
                context.getString(R.string.widget_up_next, state.next.episode.title),
                GlanceModifier.fillMaxWidth().padding(bottom = 4.dp),
                if (wide) TextAlign.Center else TextAlign.Start,
            )
        }
    }
}

/** Skip back, play/pause and skip forward. There is nothing to skip in before an episode was started. */
@Composable
private fun Controls(state: PlayerWidgetState, buttonSize: Dp, playSize: Dp, gap: Dp = 0.dp) {
    if (state.item == null) return
    val context = LocalContext.current
    if (state.canSkip) {
        SkipButton(
            WidgetIcons.skipBack(state.skipBackSec),
            context.getString(R.string.skip_back_seconds, state.skipBackSec),
            actionRunCallback<SkipBackAction>(),
            buttonSize,
        )
        Spacer(GlanceModifier.size(gap))
    }
    PlayButton(state, playSize)
    if (state.canSkip) {
        Spacer(GlanceModifier.size(gap))
        SkipButton(
            WidgetIcons.skipForward(state.skipForwardSec),
            context.getString(R.string.skip_forward_seconds, state.skipForwardSec),
            actionRunCallback<SkipForwardAction>(),
            buttonSize,
        )
    }
}

@Composable
private fun PlayButton(state: PlayerWidgetState, size: Dp) {
    val label = LocalContext.current.getString(if (state.isPlaying) R.string.pause else R.string.play)
    Box(
        modifier = GlanceModifier
            .size(size)
            .cornerRadius(size / 2)
            .background(ImageProvider(R.drawable.widget_circle))
            .clickable(actionRunCallback<PlayPauseAction>()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play, 26.dp, state.shade, label)
    }
}

@Composable
private fun SkipButton(icon: Int, label: String, action: Action, size: Dp) {
    Box(
        modifier = GlanceModifier.size(size).cornerRadius(size / 2).clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, 28.dp, Color.White, label)
    }
}

@Composable
private fun Icon(icon: Int, size: Dp, color: Color, label: String? = null) {
    Image(
        provider = ImageProvider(icon),
        contentDescription = label,
        colorFilter = ColorFilter.tint(ColorProvider(color)),
        modifier = GlanceModifier.size(size),
    )
}

/** Progress just above the bottom edge, for layouts without room for a bar of its own. */
@Composable
private fun ProgressLine(state: PlayerWidgetState, height: Dp) {
    if (state.progress <= 0f) return
    Box(GlanceModifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = if (height >= 88.dp) 6.dp else 3.dp)) {
        LinearProgressIndicator(
            progress = state.progress,
            modifier = GlanceModifier.fillMaxWidth().height(3.dp),
            color = ColorProvider(Color.White),
            backgroundColor = ColorProvider(TRACK),
        )
    }
}

@Composable
private fun Title(state: PlayerWidgetState, size: TextUnit, maxLines: Int, align: TextAlign = TextAlign.Start) {
    Text(
        text = state.item?.episode?.title ?: LocalContext.current.getString(R.string.widget_nothing_playing),
        maxLines = maxLines,
        style = TextStyle(color = ColorProvider(Color.White), fontSize = size, fontWeight = FontWeight.Bold, textAlign = align),
    )
}

/** The podcast's name, with whatever else there is room for. */
@Composable
private fun Details(
    state: PlayerWidgetState,
    withTimeLeft: Boolean,
    withDate: Boolean = false,
    align: TextAlign = TextAlign.Start,
) {
    val context = LocalContext.current
    val item = state.item
    val text = when {
        item == null -> context.getString(R.string.widget_nothing_playing_hint)
        state.isSuggestion -> context.getString(R.string.widget_up_next, item.podcastTitle)
        else -> listOf(
            if (withTimeLeft) timeLeft(context, state) else "",
            item.podcastTitle,
            if (withDate) Format.date(item.episode.pubDate) else "",
        ).filter { it.isNotEmpty() }.joinToString(" · ")
    }
    SmallText(text, GlanceModifier, align)
}

@Composable
private fun SmallText(text: String, modifier: GlanceModifier, align: TextAlign = TextAlign.Start) {
    Text(
        text = text,
        maxLines = 1,
        style = TextStyle(color = ColorProvider(SOFT_WHITE), fontSize = 12.sp, textAlign = align),
        modifier = modifier,
    )
}

private fun timeLeft(context: Context, state: PlayerWidgetState): String {
    val left = state.durationMs - state.positionMs
    return if (left > 0) context.getString(R.string.widget_time_left, Format.short(left)) else ""
}

private val SOFT_WHITE = Color.White.copy(alpha = 0.85f)
private val TRACK = Color.White.copy(alpha = 0.3f)
