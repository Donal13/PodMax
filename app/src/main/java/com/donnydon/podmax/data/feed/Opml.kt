package com.donnydon.podmax.data.feed

import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.db.login
import com.donnydon.podmax.data.net.FeedLogin
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class OpmlEntry(val title: String, val feedUrl: String)

object Opml {
    fun read(input: InputStream): List<OpmlEntry> {
        val p = XmlPullParserFactory.newInstance().newPullParser()
        runCatching { p.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        p.setInput(input, null)
        val out = LinkedHashMap<String, OpmlEntry>()
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && p.name.equals("outline", ignoreCase = true)) {
                var url: String? = null
                var title: String? = null
                for (i in 0 until p.attributeCount) {
                    when (p.getAttributeName(i).lowercase()) {
                        "xmlurl" -> url = p.getAttributeValue(i)
                        "title" -> title = p.getAttributeValue(i)
                        "text" -> if (title == null) title = p.getAttributeValue(i)
                    }
                }
                if (!url.isNullOrBlank()) {
                    val clean = url.trim()
                    out.putIfAbsent(clean, OpmlEntry(title.orEmpty(), clean))
                }
            }
            event = p.next()
        }
        return out.values.toList()
    }

    fun write(podcasts: List<PodcastEntity>, output: OutputStream) {
        val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US).format(Date())
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<opml version=\"2.0\">\n")
        sb.append("  <head>\n    <title>PodMax subscriptions</title>\n")
        sb.append("    <dateCreated>").append(esc(date)).append("</dateCreated>\n  </head>\n")
        sb.append("  <body>\n")
        for (p in podcasts) {
            sb.append("    <outline type=\"rss\" text=\"").append(esc(p.title))
                .append("\" title=\"").append(esc(p.title))
                .append("\" xmlUrl=\"").append(esc(FeedLogin.join(p.feedUrl, p.login))).append('"')
            p.link?.let { sb.append(" htmlUrl=\"").append(esc(it)).append('"') }
            sb.append(" />\n")
        }
        sb.append("  </body>\n</opml>\n")
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun esc(s: String) = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
