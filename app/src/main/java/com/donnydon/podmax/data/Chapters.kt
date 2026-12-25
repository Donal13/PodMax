package com.donnydon.podmax.data

import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.ChapterFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

data class Chapter(
    val startMs: Long,
    val title: String,
    val imageUrl: String? = null,
    val url: String? = null,
)

object Chapters {
    private val cache = HashMap<String, List<Chapter>>()

    /** Podcasting 2.0 JSON chapters (podcast:chapters). */
    suspend fun fetchJson(url: String): List<Chapter> {
        synchronized(cache) { cache[url]?.let { return it } }
        val chapters = withContext(Dispatchers.IO) {
            runCatching {
                Http.client.await(Request.Builder().url(url).build()).use { response ->
                    if (!response.isSuccessful) return@use emptyList()
                    val arr = JSONObject(response.body!!.string()).optJSONArray("chapters")
                        ?: return@use emptyList()
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        // Chapters marked toc=false are not meant to be listed.
                        if (o.has("toc") && !o.optBoolean("toc", true)) return@mapNotNull null
                        Chapter(
                            startMs = (o.optDouble("startTime", 0.0) * 1000).toLong(),
                            title = o.optString("title").ifBlank { "Chapter ${i + 1}" },
                            imageUrl = o.optString("img").ifBlank { null },
                            url = o.optString("url").ifBlank { null },
                        )
                    }.sortedBy { it.startMs }
                }
            }.getOrDefault(emptyList())
        }
        if (chapters.isNotEmpty()) synchronized(cache) { cache[url] = chapters }
        return chapters
    }

    /** Chapters embedded in an MP3's ID3 tag (CHAP frames). */
    @androidx.annotation.OptIn(UnstableApi::class)
    fun fromTracks(tracks: Tracks): List<Chapter> {
        val out = ArrayList<Chapter>()
        for (group in tracks.groups) {
            if (group.type != C.TRACK_TYPE_AUDIO) continue
            for (i in 0 until group.length) {
                val metadata = group.getTrackFormat(i).metadata ?: continue
                for (m in 0 until metadata.length()) {
                    val frame = metadata.get(m) as? ChapterFrame ?: continue
                    var title: String? = null
                    for (s in 0 until frame.subFrameCount) {
                        val sub = frame.getSubFrame(s)
                        if (sub is TextInformationFrame && sub.id == "TIT2") title = sub.values.firstOrNull()
                    }
                    out += Chapter(frame.startTimeMs.toLong(), title ?: "Chapter ${out.size + 1}")
                }
                if (out.isNotEmpty()) return out.sortedBy { it.startMs }
            }
        }
        return out
    }

    fun indexAt(chapters: List<Chapter>, positionMs: Long): Int =
        chapters.indexOfLast { it.startMs <= positionMs }
}
