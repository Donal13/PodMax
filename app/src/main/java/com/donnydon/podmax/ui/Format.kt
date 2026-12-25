package com.donnydon.podmax.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

object Format {
    /** 1:02:03 or 2:03 */
    fun clock(ms: Long): String {
        val total = (ms.coerceAtLeast(0) / 1000)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** "1h 5m" / "42m" / "30s" */
    fun short(ms: Long): String {
        val totalMin = (ms / 60_000.0).roundToInt()
        if (ms in 1 until 60_000) return "${(ms / 1000).coerceAtLeast(1)}s"
        val h = totalMin / 60
        val m = totalMin % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    fun date(epochMs: Long): String {
        if (epochMs <= 0) return ""
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = epochMs }
        val days = ((startOfDay(now) - startOfDay(then)) / 86_400_000L).toInt()
        return when {
            days == 0 -> "Today"
            days == 1 -> "Yesterday"
            days in 2..6 -> SimpleDateFormat("EEEE", Locale.getDefault()).format(Date(epochMs))
            now.get(Calendar.YEAR) == then.get(Calendar.YEAR) ->
                SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(epochMs))
            else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(epochMs))
        }
    }

    private fun startOfDay(c: Calendar): Long = (c.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun bytes(b: Long): String = when {
        b >= 1L shl 30 -> String.format(Locale.getDefault(), "%.1f GB", b / (1L shl 30).toDouble())
        b >= 1L shl 20 -> String.format(Locale.getDefault(), "%.0f MB", b / (1L shl 20).toDouble())
        b >= 1L shl 10 -> String.format(Locale.getDefault(), "%.0f KB", b / (1L shl 10).toDouble())
        else -> "$b B"
    }

    fun speed(s: Float): String {
        val r = (s * 100).roundToInt() / 100f
        val text = if (r % 1f == 0f) String.format(Locale.US, "%.1f", r) else r.toString().trimEnd('0')
        return "${text}×"
    }

    fun hoursMinutes(ms: Long): String {
        val totalMin = ms / 60_000
        val d = totalMin / (60 * 24)
        val h = (totalMin / 60) % 24
        val m = totalMin % 60
        return when {
            d > 0 -> "${d}d ${h}h ${m}m"
            h > 0 -> "${h}h ${m}m"
            else -> "${m}m"
        }
    }
}

object ShowNotes {
    const val SEEK_SCHEME = "podmax-seek:"
    private val timestamp = Regex("(?<![\\d:])((\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?![\\d:])")
    private val tagSplit = Regex("(<[^>]*>)")

    /** Plain text from HTML, for one-line previews. */
    fun plain(html: String): String =
        AnnotatedString.fromHtml(prepare(html, linkTimestamps = false)).text
            .replace(Regex("\\s+"), " ").trim()

    fun annotated(html: String, linkColor: Color, onLink: LinkInteractionListener): AnnotatedString =
        AnnotatedString.fromHtml(
            prepare(html, linkTimestamps = true),
            linkStyles = TextLinkStyles(
                style = SpanStyle(color = linkColor, fontWeight = FontWeight.Medium, textDecoration = TextDecoration.Underline),
            ),
            linkInteractionListener = onLink,
        )

    private fun prepare(raw: String, linkTimestamps: Boolean): String {
        var html = raw.trim()
        if (!html.contains('<')) {
            html = html.replace("&", "&amp;").replace("\r\n", "\n").replace("\n", "<br>")
        }
        // Drop images and scripts; we only render text.
        html = html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), "")
            .replace(Regex("(?i)<img[^>]*>"), "")
        if (!linkTimestamps) return html
        // Turn "12:34" / "1:02:03" in text (not inside tags or links) into seek links.
        val sb = StringBuilder()
        var insideLink = 0
        var last = 0
        for (m in tagSplit.findAll(html)) {
            val text = html.substring(last, m.range.first)
            sb.append(if (insideLink > 0) text else linkify(text))
            val tag = m.value
            if (tag.startsWith("<a", ignoreCase = true) && !tag.startsWith("<abbr", true)) insideLink++
            if (tag.startsWith("</a", ignoreCase = true)) insideLink = (insideLink - 1).coerceAtLeast(0)
            sb.append(tag)
            last = m.range.last + 1
        }
        val tail = html.substring(last)
        sb.append(if (insideLink > 0) tail else linkify(tail))
        return sb.toString()
    }

    private fun linkify(text: String): String = timestamp.replace(text) { m ->
        val h = m.groupValues[2].toIntOrNull() ?: 0
        val min = m.groupValues[3].toInt()
        val sec = m.groupValues[4].toInt()
        if (sec >= 60 || (h > 0 && min >= 60)) return@replace m.value
        val ms = ((h * 3600L) + min * 60L + sec) * 1000L
        "<a href=\"$SEEK_SCHEME$ms\">${m.value}</a>"
    }
}
