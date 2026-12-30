package com.donnydon.podmax.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.media3.session.R as SessionR
import com.donnydon.podmax.R
import com.donnydon.podmax.ui.components.mainColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Cover art made ready to put white text and buttons on. */
internal class WidgetCover private constructor(
    val url: String,
    private val art: Bitmap,
    /** The cover's main color, dark enough for white text and buttons. */
    private val panel: Int,
    /** A very dark tone of it, to darken the cover with. */
    val shade: Int,
    /** From 0 (black) to 1 (white), on average. */
    private val brightness: Float,
) {
    private fun drawPicture(canvas: Canvas, picture: Rect, plan: PlayerWidgetPlan) {
        canvas.drawBitmap(art, middleOf(art, picture.width(), picture.height()), picture, Paint(Paint.FILTER_BITMAP_FLAG))
        val dim = when {
            plan.layout == PlayerWidgetLayout.BUTTON -> 0.3f * brightness
            plan.layout == PlayerWidgetLayout.CARD -> 0.15f * brightness
            // The text covers all of it.
            plan.showText -> 0.55f + 0.25f * brightness
            else -> 0f
        }
        canvas.drawRect(picture, Paint().apply { color = shadeAt(dim) })
        if (plan.layout == PlayerWidgetLayout.CARD) {
            // Clear at the top and dark behind the text.
            val text = (plan.textTop / plan.pictureHeight).coerceIn(0.02f, 0.95f)
            val fade = LinearGradient(
                0f, 0f, 0f, picture.bottom.toFloat(),
                intArrayOf(shadeAt(0f), shadeAt(0.1f), shadeAt(0.62f), shadeAt(0.82f)),
                floatArrayOf(0f, text * 0.45f, text, 1f), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(picture, Paint().apply { shader = fade })
        }
    }

    private fun shadeAt(alpha: Float): Int = ColorUtils.setAlphaComponent(shade, (alpha * 255).roundToInt())

    companion object {
        /** PodMax's own color, for when there's no cover. The same as in the preview's drawables. */
        private const val OWN_PANEL = 0xFFAD3A0B.toInt()
        const val OWN_SHADE = 0xFF4A1A08.toInt()

        const val CORNER_DP = 24

        /** Of white on the panel. Its small text is slightly see-through and needs some to spare. */
        private const val PANEL_CONTRAST = 6.0

        private const val COVER_PX = 720

        /** Android limits how much memory a widget's pictures may use together, by the size of the screen. */
        private const val MAX_SCREENS = 0.35f

        /** The last one, as the widget is redrawn often and the cover rarely changes. */
        @Volatile private var last: WidgetCover? = null

        suspend fun load(context: Context, url: String?): WidgetCover? {
            if (url.isNullOrBlank()) return null
            last?.takeIf { it.url == url }?.let { return it }
            return try {
                val art = WidgetArt.load(context, url, COVER_PX) ?: return null
                withContext(Dispatchers.Default) {
                    val main = mainColor(art) ?: Color.DKGRAY
                    WidgetCover(url, art, panelOf(main), shadeOf(main), brightnessOf(art)).also { last = it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }

        private fun panelOf(color: Int): Int {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color, hsl)
            hsl[1] = hsl[1].coerceAtMost(0.65f)
            hsl[2] = hsl[2].coerceIn(0.15f, 0.5f)
            while (ColorUtils.calculateContrast(Color.WHITE, ColorUtils.HSLToColor(hsl)) < PANEL_CONTRAST) hsl[2] -= 0.01f
            return ColorUtils.HSLToColor(hsl)
        }

        private fun shadeOf(color: Int): Int {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color, hsl)
            hsl[1] = hsl[1].coerceAtMost(0.6f)
            hsl[2] = hsl[2].coerceAtMost(0.1f)
            return ColorUtils.HSLToColor(hsl)
        }

        private fun brightnessOf(art: Bitmap): Float {
            val side = 48
            val pixels = IntArray(side * side)
            art.scale(side, side).getPixels(pixels, 0, side, 0, 0, side, side)
            return pixels.map { Color.luminance(it) }.average().toFloat()
        }

        /**
         * The whole background of a widget of this size in dp: the cover behind the text, darkened
         * enough to read it (more for a bright one), and its main color behind the buttons. PodMax's
         * own color without a [cover], and only that when nothing is playing ([plan] is null). One
         * picture, so the parts always meet and it can bring its own round corners before Android 12.
         */
        fun draw(context: Context, cover: WidgetCover?, plan: PlayerWidgetPlan?, width: Float, height: Float): Bitmap {
            val screen = context.resources.displayMetrics
            val most = sqrt(MAX_SCREENS * screen.widthPixels * screen.heightPixels / (width * height))
            val scale = minOf(screen.density, most)
            val w = (width * scale).roundToInt().coerceAtLeast(1)
            val h = (height * scale).roundToInt().coerceAtLeast(1)
            val bitmap = createBitmap(w, h)
            val canvas = Canvas(bitmap)
            canvas.drawColor(cover?.panel ?: OWN_PANEL)
            val picture = Rect(
                0, 0,
                if (plan != null) (plan.pictureWidth * scale).roundToInt() else w,
                if (plan != null) (plan.pictureHeight * scale).roundToInt() else h,
            )
            if (picture.isEmpty) {
                // The controls need all the room.
            } else if (cover != null && plan != null) {
                cover.drawPicture(canvas, picture, plan)
            } else {
                val own = LinearGradient(
                    0f, 0f, picture.right.toFloat(), picture.bottom.toFloat(), OWN_PANEL, OWN_SHADE, Shader.TileMode.CLAMP,
                )
                canvas.drawRect(picture, Paint().apply { shader = own })
            }
            return if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) rounded(bitmap, CORNER_DP * scale) else bitmap
        }

        /** The largest part from the middle of [art] with the proportions of [w] by [h]. */
        private fun middleOf(art: Bitmap, w: Int, h: Int): Rect {
            val fit = minOf(art.width.toFloat() / w, art.height.toFloat() / h)
            val x = ((art.width - w * fit) / 2).roundToInt()
            val y = ((art.height - h * fit) / 2).roundToInt()
            return Rect(x, y, art.width - x, art.height - y)
        }

        private fun rounded(bitmap: Bitmap, radius: Float): Bitmap {
            val result = createBitmap(bitmap.width, bitmap.height)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            Canvas(result).drawRoundRect(RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), radius, radius, paint)
            return result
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
