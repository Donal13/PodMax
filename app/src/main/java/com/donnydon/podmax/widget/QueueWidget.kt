package com.donnydon.podmax.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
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
import androidx.glance.text.TextStyle
import com.donnydon.podmax.PodMaxApp
import com.donnydon.podmax.R
import com.donnydon.podmax.data.db.EpisodeItem

class QueueWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = QueueWidget()
}

/** The Up Next queue; tap an episode to play it. */
class QueueWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val container = (context.applicationContext as PodMaxApp).container
        val queueFlow = container.db.episodeDao().observeQueue()
        provideContent {
            val queue by queueFlow.collectAsState(initial = emptyList())
            val nowPlaying by container.nowPlaying.state.collectAsState()
            val shown = queue.take(MAX_ITEMS)
            val arts by produceState<Map<String, Bitmap>>(emptyMap(), shown.map { it.artwork }) {
                val map = HashMap<String, Bitmap>()
                for (url in shown.mapNotNull { it.artwork }.distinct()) {
                    runCatching { WidgetArt.load(context, url, sizePx = 120) }.getOrNull()?.let { map[url] = it }
                }
                value = map
            }
            GlanceTheme {
                QueueContent(
                    queue = shown,
                    total = queue.size,
                    arts = arts,
                    playingId = if (nowPlaying.isPlaying) nowPlaying.episodeId else -1,
                )
            }
        }
    }

    private companion object {
        const val MAX_ITEMS = 15
    }
}

@Composable
private fun QueueContent(queue: List<EpisodeItem>, total: Int, arts: Map<String, Bitmap>, playingId: Long) {
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .cornerRadius(20.dp)
            .background(GlanceTheme.colors.widgetBackground)
            .padding(12.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth().clickable(actionStartActivity(WidgetCommands.openAppIntent(context))),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = context.getString(R.string.tab_queue),
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier.defaultWeight(),
            )
            if (total > 0) {
                Text(
                    text = context.resources.getQuantityString(R.plurals.episode_count, total, total),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                )
            }
        }
        Spacer(GlanceModifier.height(8.dp))
        if (queue.isEmpty()) {
            Box(modifier = GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = context.getString(R.string.queue_empty_widget),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 13.sp),
                )
            }
        } else {
            LazyColumn(modifier = GlanceModifier.fillMaxSize()) {
                items(queue, itemId = { it.id }) { item ->
                    val play = actionRunCallback<PlayEpisodeAction>(
                        actionParametersOf(PlayEpisodeAction.EPISODE_ID to item.id)
                    )
                    Row(
                        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(play),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(arts[item.artwork], GlanceModifier.size(44.dp).cornerRadius(10.dp))
                        Column(modifier = GlanceModifier.defaultWeight().padding(horizontal = 10.dp)) {
                            TitleText(item.episode.title, maxLines = 2)
                            SubtitleText(item.podcastTitle)
                        }
                        CircleIconButton(
                            imageProvider = ImageProvider(
                                if (item.id == playingId) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
                            ),
                            contentDescription = context.getString(R.string.play),
                            onClick = play,
                            backgroundColor = GlanceTheme.colors.secondaryContainer,
                            contentColor = GlanceTheme.colors.onSecondaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Artwork(art: Bitmap?, modifier: GlanceModifier) {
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
private fun TitleText(text: String, maxLines: Int) {
    Text(
        text = text,
        maxLines = maxLines,
        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
    )
}

@Composable
private fun SubtitleText(text: String) {
    Text(
        text = text,
        maxLines = 1,
        style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
    )
}
