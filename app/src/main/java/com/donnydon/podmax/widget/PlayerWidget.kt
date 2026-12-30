package com.donnydon.podmax.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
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
import androidx.glance.layout.width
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

/**
 * Now-playing widget: the text on the cover, the controls on its main color. From a single play
 * button up to a card with everything.
 */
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
    /** For icons on white. */
    val shade get() = Color(cover?.shade ?: WidgetCover.OWN_SHADE)
}

@Composable
private fun PlayerWidgetContent(state: PlayerWidgetState) {
    val context = LocalContext.current
    val size = LocalSize.current
    val width = size.width.value
    val height = size.height.value
    val fontScale = context.resources.configuration.fontScale
    val plan = state.item?.let {
        PlayerWidgetPlan(width, height, fontScale, it.episode.title, state.canSkip, hasNext = state.next != null && !state.isSuggestion)
    }
    val background = remember(state.cover, size, plan?.pictureWidth, plan?.pictureHeight, plan?.textTop) {
        WidgetCover.draw(context, state.cover, plan, width, height)
    }
    val open = if (state.item != null) WidgetCommands.openPlayerIntent(context) else WidgetCommands.openAppIntent(context)

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(WidgetCover.CORNER_DP.dp)
            .clickable(actionStartActivity(open)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(background),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = GlanceModifier.fillMaxSize(),
        )
        when (plan?.layout) {
            null -> NothingPlaying(PlayerWidgetLayout.of(width, height))
            PlayerWidgetLayout.BUTTON -> PlayButton(state, plan.play.dp)
            PlayerWidgetLayout.ROW -> RowLayout(state, plan)
            PlayerWidgetLayout.STACK -> StackLayout(state, plan)
            PlayerWidgetLayout.CARD -> CardLayout(state, plan)
        }
    }
}

@Composable
private fun NothingPlaying(layout: PlayerWidgetLayout) {
    val context = LocalContext.current
    Column(GlanceModifier.padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (layout == PlayerWidgetLayout.BUTTON || layout == PlayerWidgetLayout.CARD) {
            Icon(R.drawable.ic_widget_podcast, 32.dp, Color.White, context.getString(R.string.widget_nothing_playing))
        }
        if (layout != PlayerWidgetLayout.BUTTON) {
            Title(context.getString(R.string.widget_nothing_playing), size = 15, maxLines = 1)
            SmallText(context.getString(R.string.widget_nothing_playing_hint))
        }
    }
}

/** The text with the controls next to it. */
@Composable
private fun RowLayout(state: PlayerWidgetState, plan: PlayerWidgetPlan) {
    val wide = LocalSize.current.width.value >= PlayerWidgetPlan.WIDE_ROW
    Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.width(plan.pictureWidth.dp).padding(start = 14.dp, end = 4.dp)) {
            if (plan.showText) {
                Title(state, plan)
                if (plan.showDetails) SmallText(details(state, withTimeLeft = wide))
            }
        }
        Spacer(GlanceModifier.width(plan.panelSide.dp))
        Controls(state, plan)
    }
    ProgressLine(state)
}

/** The text with the controls below it. */
@Composable
private fun StackLayout(state: PlayerWidgetState, plan: PlayerWidgetPlan) {
    Column(modifier = GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            modifier = GlanceModifier.fillMaxWidth().height(plan.pictureHeight.dp).padding(horizontal = PlayerWidgetPlan.SIDE.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Title(state, plan, TextAlign.Center)
            if (plan.showDetails) SmallText(details(state, withTimeLeft = false), align = TextAlign.Center)
        }
        Spacer(GlanceModifier.height(2.dp))
        Controls(state, plan)
    }
    ProgressLine(state)
}

/** The text at the bottom of the cover, with everything else below it. */
@Composable
private fun CardLayout(state: PlayerWidgetState, plan: PlayerWidgetPlan) {
    val context = LocalContext.current
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Column(
            modifier = GlanceModifier.fillMaxWidth().height(plan.pictureHeight.dp)
                .padding(horizontal = PlayerWidgetPlan.SIDE.dp).padding(bottom = PlayerWidgetPlan.TEXT_BOTTOM.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Title(state, plan)
            if (plan.showDetails) SmallText(details(state, withTimeLeft = !plan.showTimes, withDate = plan.showTimes))
        }
        Column(GlanceModifier.fillMaxWidth().padding(horizontal = PlayerWidgetPlan.SIDE.dp)) {
            Box(GlanceModifier.fillMaxWidth().height(PlayerWidgetPlan.BAR.dp).padding(top = 6.dp)) { Progress(state, 4.dp) }
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (plan.showTimes) {
                    val played = if (state.positionMs > 0) Format.short(state.positionMs) else ""
                    SmallText(played, GlanceModifier.defaultWeight())
                }
                Controls(state, plan)
                if (plan.showTimes) SmallText(timeLeft(context, state), GlanceModifier.defaultWeight(), TextAlign.End)
            }
            if (plan.showNext && state.next != null) {
                SmallText(
                    context.getString(R.string.widget_up_next, state.next.episode.title),
                    GlanceModifier.fillMaxWidth().padding(top = PlayerWidgetPlan.NEXT_TOP.dp),
                    if (plan.showTimes) TextAlign.Center else TextAlign.Start,
                )
            }
        }
    }
}

/** Skip back, play/pause and skip forward. There is nothing to skip in before an episode was started. */
@Composable
private fun Controls(state: PlayerWidgetState, plan: PlayerWidgetPlan) {
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (state.canSkip) {
            SkipButton(
                WidgetIcons.skipBack(state.skipBackSec),
                context.getString(R.string.skip_back_seconds, state.skipBackSec),
                actionRunCallback<SkipBackAction>(),
                plan.button.dp,
            )
            Spacer(GlanceModifier.width(plan.gap.dp))
        }
        PlayButton(state, plan.play.dp)
        if (state.canSkip) {
            Spacer(GlanceModifier.width(plan.gap.dp))
            SkipButton(
                WidgetIcons.skipForward(state.skipForwardSec),
                context.getString(R.string.skip_forward_seconds, state.skipForwardSec),
                actionRunCallback<SkipForwardAction>(),
                plan.button.dp,
            )
        }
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
        Icon(if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play, size * 0.58f, state.shade, label)
    }
}

@Composable
private fun SkipButton(icon: Int, label: String, action: Action, size: Dp) {
    Box(
        modifier = GlanceModifier.size(size).cornerRadius(size / 2).clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, minOf(size, 28.dp), Color.White, label)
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

@Composable
private fun Progress(state: PlayerWidgetState, height: Dp) = LinearProgressIndicator(
    progress = state.progress,
    modifier = GlanceModifier.fillMaxWidth().height(height),
    color = ColorProvider(Color.White),
    backgroundColor = ColorProvider(TRACK),
)

/** Progress just above the bottom edge, for layouts without room for a bar of its own. */
@Composable
private fun ProgressLine(state: PlayerWidgetState) {
    if (state.progress <= 0f) return
    val low = LocalSize.current.height < 88.dp
    Box(
        modifier = GlanceModifier.fillMaxSize().padding(horizontal = 22.dp).padding(bottom = if (low) 3.dp else 6.dp),
        contentAlignment = Alignment.BottomCenter,
    ) { Progress(state, 3.dp) }
}

@Composable
private fun Title(state: PlayerWidgetState, plan: PlayerWidgetPlan, align: TextAlign = TextAlign.Start) =
    Title(state.item?.episode?.title.orEmpty(), plan.titleSize, plan.titleLines, align)

@Composable
private fun Title(text: String, size: Int, maxLines: Int, align: TextAlign = TextAlign.Start) {
    Text(
        text = text,
        maxLines = maxLines,
        style = TextStyle(color = ColorProvider(Color.White), fontSize = size.sp, fontWeight = FontWeight.Bold, textAlign = align),
    )
}

@Composable
private fun SmallText(text: String, modifier: GlanceModifier = GlanceModifier, align: TextAlign = TextAlign.Start) {
    Text(
        text = text,
        maxLines = 1,
        style = TextStyle(color = ColorProvider(SOFT_WHITE), fontSize = 12.sp, textAlign = align),
        modifier = modifier,
    )
}

/** The podcast's name, with whatever else there is room for. */
@Composable
private fun details(state: PlayerWidgetState, withTimeLeft: Boolean, withDate: Boolean = false): String {
    val context = LocalContext.current
    val item = state.item ?: return ""
    if (state.isSuggestion) return context.getString(R.string.widget_up_next, item.podcastTitle)
    return listOf(
        if (withTimeLeft) timeLeft(context, state) else "",
        item.podcastTitle,
        if (withDate) Format.date(item.episode.pubDate) else "",
    ).filter { it.isNotEmpty() }.joinToString(" · ")
}

private fun timeLeft(context: Context, state: PlayerWidgetState): String {
    val left = state.durationMs - state.positionMs
    return if (left > 0) context.getString(R.string.widget_time_left, Format.short(left)) else ""
}

private val SOFT_WHITE = Color.White.copy(alpha = 0.85f)
private val TRACK = Color.White.copy(alpha = 0.3f)
