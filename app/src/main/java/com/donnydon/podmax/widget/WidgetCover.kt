package com.donnydon.podmax.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color.luminance
import android.graphics.Color.rgb
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.blue
import androidx.core.graphics.green
import androidx.core.graphics.red
import androidx.core.graphics.scale
import androidx.media3.session.R as SessionR
import androidx.palette.graphics.Palette
import com.donnydon.podmax.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Cover art to put text on. */
class WidgetCover private constructor(
    val url: String,
    val bitmap: Bitmap,
    /** For small widgets, where the title would run right across the words most covers have on them. */
    val blurred: Bitmap,
    /** A very dark tone of the cover's main color, to darken it with. */
    val shade: Color,
    /** From 0 (black) to 1 (white), on average. */
    val brightness: Float,
) {
    companion object {
        /** Behind the text when there's no cover: a dark tone of PodMax's own color. */
        val NO_COVER_SHADE = Color(0xFF4A1A08)

        private const val SIZE_PX = 720
        private const val BLURRED_PX = 120
        private const val BLUR_RADIUS = 2
        private const val BLUR_PASSES = 3

        suspend fun load(context: Context, url: String?): WidgetCover? {
            if (url.isNullOrBlank()) return null
            return try {
                val bitmap = WidgetArt.load(context, url, SIZE_PX) ?: return null
                withContext(Dispatchers.Default) {
                    val pixels = blur(bitmap)
                    WidgetCover(
                        url = url,
                        bitmap = bitmap,
                        blurred = Bitmap.createBitmap(pixels, BLURRED_PX, BLURRED_PX, Bitmap.Config.ARGB_8888),
                        shade = shadeOf(bitmap),
                        brightness = pixels.map { luminance(it) }.average().toFloat(),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        private fun shadeOf(bitmap: Bitmap): Color {
            val hsl = Palette.from(bitmap).generate().dominantSwatch?.hsl?.copyOf() ?: return Color.Black
            hsl[1] = hsl[1].coerceAtMost(0.6f)
            hsl[2] = hsl[2].coerceAtMost(0.1f)
            return Color(ColorUtils.HSLToColor(hsl))
        }

        /** The cover at [BLURRED_PX] square, blurred. The widget stretches it, which smooths it further. */
        private fun blur(bitmap: Bitmap): IntArray {
            var pixels = IntArray(BLURRED_PX * BLURRED_PX)
            bitmap.scale(BLURRED_PX, BLURRED_PX).getPixels(pixels, 0, BLURRED_PX, 0, 0, BLURRED_PX, BLURRED_PX)
            repeat(BLUR_PASSES) { pixels = blurRows(blurRows(pixels)) }
            return pixels
        }

        /** Averages each pixel with its neighbors in the row, and turns rows into columns for the next time. */
        private fun blurRows(from: IntArray): IntArray {
            val to = IntArray(from.size)
            val count = 2 * BLUR_RADIUS + 1
            for (y in 0 until BLURRED_PX) for (x in 0 until BLURRED_PX) {
                var r = 0
                var g = 0
                var b = 0
                for (i in x - BLUR_RADIUS..x + BLUR_RADIUS) {
                    val c = from[y * BLURRED_PX + i.coerceIn(0, BLURRED_PX - 1)]
                    r += c.red
                    g += c.green
                    b += c.blue
                }
                to[x * BLURRED_PX + y] = rgb(r / count, g / count, b / count)
            }
            return to
        }
    }
}

/** The icons with the number of seconds on them, as in the notification. */
internal object WidgetIcons {
    fun skipBack(seconds: Int): Int = when (seconds) {
        5 -> SessionR.drawable.media3_icon_skip_back_5
        10 -> SessionR.drawable.media3_icon_skip_back_10
        15 -> SessionR.drawable.media3_icon_skip_back_15
        30 -> SessionR.drawable.media3_icon_skip_back_30
        else -> R.drawable.ic_widget_replay
    }

    fun skipForward(seconds: Int): Int = when (seconds) {
        5 -> SessionR.drawable.media3_icon_skip_forward_5
        10 -> SessionR.drawable.media3_icon_skip_forward_10
        15 -> SessionR.drawable.media3_icon_skip_forward_15
        30 -> SessionR.drawable.media3_icon_skip_forward_30
        else -> R.drawable.ic_widget_forward
    }
}
