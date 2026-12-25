package com.donnydon.podmax.data.search

import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.net.await
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import android.util.Log
import java.io.IOException
import java.util.Locale

data class DirectoryPodcast(
    val title: String,
    val author: String,
    val feedUrl: String,
    val artworkUrl: String?,
    val genre: String?,
)

/**
 * Searches Apple's public podcast directory. No account or API key; requests carry only the
 * search term and a country code, never anything about the listener.
 */
class PodcastDirectory {
    suspend fun search(term: String): List<DirectoryPodcast> = withContext(Dispatchers.IO) {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("media", "podcast")
            .addQueryParameter("entity", "podcast")
            .addQueryParameter("limit", "50")
            .addQueryParameter("term", term)
            .build()
        parseLookup(getJson(url.toString()))
    }

    suspend fun top(country: String = defaultCountry()): List<DirectoryPodcast> = withContext(Dispatchers.IO) {
        val ids = topIds(country)
        if (ids.isEmpty()) return@withContext emptyList()
        val byId = parseLookupWithIds(
            getJson("https://itunes.apple.com/lookup?country=$country&entity=podcast&id=" + ids.joinToString(","))
        )
        // Keep chart order.
        ids.mapNotNull { byId[it] }
    }

    /** Chart positions, from Apple's current chart feed or, if that's down, its older one. */
    private suspend fun topIds(country: String): List<String> {
        val current = "https://rss.marketingtools.apple.com/api/v2/$country/podcasts/top/50/podcasts.json"
        repeat(2) {
            runCatching {
                val results = getJson(current).optJSONObject("feed")?.optJSONArray("results")
                if (results != null && results.length() > 0) {
                    return (0 until results.length()).mapNotNull { i ->
                        results.optJSONObject(i)?.optString("id")?.ifBlank { null }
                    }
                }
            }.onFailure { Log.w(TAG, "Chart feed failed", it) }
        }
        val legacy = getJson("https://itunes.apple.com/$country/rss/toppodcasts/limit=50/json")
        val entries = legacy.optJSONObject("feed")?.optJSONArray("entry") ?: return emptyList()
        return (0 until entries.length()).mapNotNull { i ->
            entries.optJSONObject(i)?.optJSONObject("id")?.optJSONObject("attributes")?.optString("im:id")?.ifBlank { null }
        }
    }

    private fun parseLookupWithIds(json: JSONObject): Map<String, DirectoryPodcast> {
        val arr = json.optJSONArray("results") ?: return emptyMap()
        val parsed = parseLookup(json)
        val out = HashMap<String, DirectoryPodcast>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optLong("collectionId").takeIf { it > 0 }?.toString() ?: continue
            val feed = o.optString("feedUrl")
            parsed.firstOrNull { it.feedUrl == feed }?.let { out[id] = it }
        }
        return out
    }

    private suspend fun getJson(url: String): JSONObject {
        val response = Http.client.await(Request.Builder().url(url).build())
        response.use {
            if (!it.isSuccessful) throw IOException("Directory returned HTTP ${it.code}")
            return JSONObject(it.body!!.string())
        }
    }

    private fun parseLookup(json: JSONObject): List<DirectoryPodcast> {
        val arr = json.optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val feed = o.optString("feedUrl").ifBlank { return@mapNotNull null }
            DirectoryPodcast(
                title = o.optString("collectionName").ifBlank { o.optString("trackName") },
                author = o.optString("artistName"),
                feedUrl = feed,
                artworkUrl = o.optString("artworkUrl600").ifBlank { o.optString("artworkUrl100") }.ifBlank { null },
                genre = o.optString("primaryGenreName").ifBlank { null },
            )
        }
    }

    companion object {
        private const val TAG = "PodcastDirectory"

        fun defaultCountry(): String {
            val c = Locale.getDefault().country.lowercase()
            return if (c.length == 2) c else "us"
        }
    }
}
