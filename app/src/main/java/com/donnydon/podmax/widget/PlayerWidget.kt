package com.donnydon.podmax.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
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
import androidx.glance.appwidget.components.CircleIconButton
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
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.donnydon.podmax.PodMaxApp
import com.donnydon.podmax.R
import com.donnydon.podmax.data.db.EpisodeItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class PlayerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = PlayerWidget()
}

/** Now-playing widget: resizable from a single play button up to full controls with progress. */
class PlayerWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Responsive(setOf(TINY, ROW, MID_ROW, WIDE_ROW, LARGE, WIDE_LARGE, TALL))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as PodMaxApp).container
        provideContent {
            val nowPlaying by container.nowPlaying.state.collectAsState()
            val settings by container.settings.settings.collectAsState()
            val episodeId = nowPlaying.episodeId.takeIf { it > 0 } ?: settings.lastEpisodeId
            val dao = container.db.episodeDao()
            val itemFlow: Flow<EpisodeItem?> = remember(episodeId) {
                if (episodeId > 0) dao.observeItem(episodeId) else dao.observeQueue().map { it.firstOrNull() }
            }
            val item by itemFlow.collectAsState(initial = null)
            val art by produceState<Bitmap?>(null, item?.artwork) {
                value = runCatching { WidgetArt.load(context, item?.artwork) }.getOrNull()
            }
            val isCurrent = item != null && item?.id == nowPlaying.episodeId && nowPlaying.serviceAlive
            val position = if (isCurrent) nowPlaying.positionMs else item?.episode?.positionMs ?: 0
            val duration = if (isCurrent && nowPlaying.durationMs > 0) nowPlaying.durationMs else item?.episode?.durationMs ?: 0
            GlanceTheme {
                PlayerWidgetContent(
                    item = item,
                    art = art,
                    isPlaying = isCurrent && nowPlaying.isPlaying,
                    progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                    upNext = episodeId <= 0,
                )
            }
        }
    }

    companion object {
        // The launcher shows the bucket closest to the widget's real size, so each layout
        // comes in a narrow and a wide variant.
        val TINY = DpSize(57.dp, 50.dp)
        val ROW = DpSize(150.dp, 50.dp)
        val MID_ROW = DpSize(200.dp, 50.dp)
        val WIDE_ROW = DpSize(260.dp, 50.dp)
        val LARGE = DpSize(200.dp, 120.dp)
        val WIDE_LARGE = DpSize(260.dp, 120.dp)
        val TALL = DpSize(260.dp, 180.dp)
    }
}

@Composable
private fun PlayerWidgetContent(
    item: EpisodeItem?,
    art: Bitmap?,
    isPlaying: Boolean,
    progress: Float,
    upNext: Boolean,
) {
    val context = LocalContext.current
    val size = LocalSize.current
    val openPlayer: Action = actionStartActivity(
        if (item != null) WidgetCommands.openPlayerIntent(context) else WidgetCommands.openAppIntent(context)
    )
    val playPause = actionRunCallback<PlayPauseAction>()
    val playIcon = ImageProvider(if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play)
    val playLabel = context.getString(if (isPlaying) R.string.pause else R.string.play)
    val title = item?.episode?.title ?: context.getString(R.string.widget_nothing_playing)
    val subtitle = when {
        item == null -> context.getString(R.string.widget_nothing_playing_hint)
        upNext -> context.getString(R.string.widget_up_next, item.podcastTitle)
        else -> item.podcastTitle
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(20.dp)
            .background(GlanceTheme.colors.widgetBackground),
    ) {
        when {
            size.width < ROW_MIN_WIDTH -> {
                // Just artwork with a play button on top.
                Box(
                    modifier = GlanceModifier.fillMaxSize().clickable(openPlayer),
                    contentAlignment = Alignment.Center,
                ) {
                    Artwork(art, GlanceModifier.fillMaxSize())
                    CircleIconButton(
                        imageProvider = playIcon,
                        contentDescription = playLabel,
                        onClick = playPause,
                        backgroundColor = GlanceTheme.colors.primary,
                        contentColor = GlanceTheme.colors.onPrimary,
                    )
                }
            }
            size.height < LARGE_MIN_HEIGHT -> {
                Row(
                    modifier = GlanceModifier.fillMaxSize().padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(
                        art,
                        GlanceModifier.size((size.height - 12.dp).coerceAtLeast(36.dp)).cornerRadius(14.dp).clickable(openPlayer),
                    )
                    Column(
                        modifier = GlanceModifier.defaultWeight().padding(horizontal = 10.dp).clickable(openPlayer),
                    ) {
                        TitleText(title, maxLines = 1)
                        SubtitleText(subtitle)
                    }
                    if (item != null && !upNext && size.width >= ROW_BACK_WIDTH) {
                        ControlButton(R.drawable.ic_widget_replay, context.getString(R.string.skip_back), actionRunCallback<SkipBackAction>())
                    }
                    CircleIconButton(
                        imageProvider = playIcon,
                        contentDescription = playLabel,
                        onClick = playPause,
                        backgroundColor = GlanceTheme.colors.primary,
                        contentColor = GlanceTheme.colors.onPrimary,
                    )
                    if (item != null && !upNext && size.width >= ROW_FULL_WIDTH) {
                        ControlButton(R.drawable.ic_widget_forward, context.getString(R.string.skip_forward), actionRunCallback<SkipForwardAction>())
                    }
                }
            }
            else -> {
                Column(modifier = GlanceModifier.fillMaxSize().padding(12.dp)) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().defaultWeight().clickable(openPlayer),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val artSize = (size.height - 96.dp).coerceIn(48.dp, 140.dp)
                        Artwork(art, GlanceModifier.size(artSize).cornerRadius(16.dp))
                        Column(modifier = GlanceModifier.defaultWeight().padding(start = 12.dp)) {
                            TitleText(title, maxLines = 2)
                            Spacer(GlanceModifier.height(2.dp))
                            SubtitleText(subtitle)
                        }
                    }
                    Spacer(GlanceModifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = progress,
                        modifier = GlanceModifier.fillMaxWidth().height(4.dp),
                        color = GlanceTheme.colors.primary,
                        backgroundColor = GlanceTheme.colors.surfaceVariant,
                    )
                    Spacer(GlanceModifier.height(6.dp))
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ControlButton(R.drawable.ic_widget_replay, context.getString(R.string.skip_back), actionRunCallback<SkipBackAction>())
                        Spacer(GlanceModifier.width(16.dp))
                        CircleIconButton(
                            imageProvider = playIcon,
                            contentDescription = playLabel,
                            onClick = playPause,
                            backgroundColor = GlanceTheme.colors.primary,
                            contentColor = GlanceTheme.colors.onPrimary,
                        )
                        Spacer(GlanceModifier.width(16.dp))
                        ControlButton(R.drawable.ic_widget_forward, context.getString(R.string.skip_forward), actionRunCallback<SkipForwardAction>())
                    }
                }
            }
        }
    }
}

@Composable
internal fun Artwork(art: Bitmap?, modifier: GlanceModifier) {
    if (art != null) {
        Image(
            provider = ImageProvider(art),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    } else {
        Box(modifier = modifier.background(GlanceTheme.colors.primaryContainer), contentAlignment = Alignment.Center) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_podcast),
                contentDescription = null,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onPrimaryContainer),
                modifier = GlanceModifier.size(28.dp),
            )
        }
    }
}

@Composable
internal fun ControlButton(icon: Int, label: String, action: Action) {
    CircleIconButton(
        imageProvider = ImageProvider(icon),
        contentDescription = label,
        onClick = action,
        backgroundColor = null,
        contentColor = GlanceTheme.colors.onSurface,
    )
}

@Composable
internal fun TitleText(text: String, maxLines: Int) {
    Text(
        text = text,
        maxLines = maxLines,
        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
    )
}

@Composable
internal fun SubtitleText(text: String) {
    Text(
        text = text,
        maxLines = 1,
        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
    )
}

private val ROW_MIN_WIDTH = 150.dp
private val ROW_BACK_WIDTH = 200.dp
private val ROW_FULL_WIDTH = 260.dp
private val LARGE_MIN_HEIGHT = 110.dp
