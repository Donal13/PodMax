package com.donnydon.podmax.data.search

import android.util.Log
import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.net.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.time.Instant

data class DirectoryPodcast(
    val title: String,
    val author: String,
    val feedUrl: String,
    val artworkUrl: String?,
    val genre: String?,
)

data class DirectoryEpisode(
    val title: String,
    val podcastTitle: String,
    val feedUrl: String,
    val guid: String,
    val artworkUrl: String?,
    val pubDate: Long,
    val durationMs: Long,
)

/**
 * Searches Apple's public podcast directory. No account or API key; requests carry only the
 * search words, a category and a country code, never anything about the listener.
 */
class PodcastDirectory {
    suspend fun search(term: String, country: String): List<DirectoryPodcast> =
        DirectoryJson.podcasts(getJson(searchUrl(term, country, "podcast")))

    suspend fun searchEpisodes(term: String, country: String): List<DirectoryEpisode> =
        DirectoryJson.episodes(getJson(searchUrl(term, country, "podcastEpisode")))

    private fun searchUrl(term: String, country: String, entity: String) =
        "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("media", "podcast")
            .addQueryParameter("entity", entity)
            .addQueryParameter("country", country)
            .addQueryParameter("limit", "50")
            .addQueryParameter("term", term)
            .build().toString()

    /** The most popular podcasts in a country, overall or in one [category], best first. */
    suspend fun top(country: String, category: Category?): List<DirectoryPodcast> {
        val ids = if (category == null) topIds(country) else legacyTopIds(country, category)
        if (ids.isEmpty()) return emptyList()
        val byId = DirectoryJson.podcastsById(
            getJson("https://itunes.apple.com/lookup?country=$country&entity=podcast&id=" + ids.joinToString(","))
        )
        // Keep chart order.
        return ids.mapNotNull { byId[it] }.distinctBy { it.feedUrl }
    }

    /** The podcasts behind Apple Podcasts ids, leaving out those without a public feed. */
    suspend fun lookup(ids: List<String>, country: String): List<DirectoryPodcast> {
        if (ids.isEmpty()) return emptyList()
        return DirectoryJson.podcasts(
            getJson("https://itunes.apple.com/lookup?country=$country&entity=podcast&id=" + ids.joinToString(","))
        )
    }

    /** Chart positions, from Apple's current chart feed or, if that's down, its older one. */
    private suspend fun topIds(country: String): List<String> {
        val current = "https://rss.marketingtools.apple.com/api/v2/$country/podcasts/top/50/podcasts.json"
        repeat(2) {
            try {
                val ids = DirectoryJson.chartIds(getJson(current))
                if (ids.isNotEmpty()) return ids
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Chart feed failed", e)
            }
        }
        return legacyTopIds(country, null)
    }

    /** Apple's older chart feed, the only one with a chart per category. */
    private suspend fun legacyTopIds(country: String, category: Category?): List<String> {
        val genre = category?.let { "/genre=${it.id}" }.orEmpty()
        return DirectoryJson.legacyChartIds(getJson("https://itunes.apple.com/$country/rss/toppodcasts/limit=50$genre/json"))
    }

    private suspend fun getJson(url: String): JSONObject = withContext(Dispatchers.IO) {
        Http.client.await(Request.Builder().url(url).build()).use {
            if (!it.isSuccessful) throw IOException("Directory returned HTTP ${it.code}")
            JSONObject(it.body!!.string())
        }
    }

    private companion object {
        const val TAG = "PodcastDirectory"
    }
}

/** Reads Apple's answers. */
internal object DirectoryJson {
    private fun JSONObject.results(): List<JSONObject> {
        val arr = optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    /** optString turns a JSON null into the text "null". */
    private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name).trim()

    private fun JSONObject.artwork(): String? = text("artworkUrl600").ifBlank { text("artworkUrl100") }.ifBlank { null }

    private fun podcast(o: JSONObject): DirectoryPodcast? {
        val feed = o.text("feedUrl").ifBlank { return null }
        return DirectoryPodcast(
            title = o.text("collectionName").ifBlank { o.text("trackName") },
            author = o.text("artistName"),
            feedUrl = feed,
            artworkUrl = o.artwork(),
            genre = o.text("primaryGenreName").ifBlank { null },
        )
    }

    /** Feeds can be listed more than once; the first one counts. */
    fun podcasts(json: JSONObject): List<DirectoryPodcast> = json.results().mapNotNull { podcast(it) }.distinctBy { it.feedUrl }

    fun podcastsById(json: JSONObject): Map<String, DirectoryPodcast> = json.results().mapNotNull { o ->
        val id = o.optLong("collectionId").takeIf { it > 0 } ?: return@mapNotNull null
        podcast(o)?.let { id.toString() to it }
    }.toMap()

    fun episodes(json: JSONObject): List<DirectoryEpisode> = json.results().mapNotNull { o ->
        val feed = o.text("feedUrl").ifBlank { return@mapNotNull null }
        val guid = o.text("episodeGuid").ifBlank { return@mapNotNull null }
        DirectoryEpisode(
            title = o.text("trackName"),
            podcastTitle = o.text("collectionName"),
            feedUrl = feed,
            guid = guid,
            artworkUrl = o.artwork(),
            pubDate = runCatching { Instant.parse(o.text("releaseDate")).toEpochMilli() }.getOrDefault(0),
            durationMs = o.optLong("trackTimeMillis").coerceAtLeast(0),
        )
    }.distinctBy { it.feedUrl to it.guid }

    fun chartIds(json: JSONObject): List<String> =
        json.optJSONObject("feed")?.results().orEmpty().mapNotNull { it.text("id").ifBlank { null } }.distinct()

    fun legacyChartIds(json: JSONObject): List<String> {
        val feed = json.optJSONObject("feed") ?: return emptyList()
        // A chart with a single podcast has an object here instead of a list.
        val arr = feed.optJSONArray("entry")
        val entries = if (arr != null) (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        else listOfNotNull(feed.optJSONObject("entry"))
        return entries.mapNotNull {
            it.optJSONObject("id")?.optJSONObject("attributes")?.text("im:id")?.ifBlank { null }
        }.distinct()
    }
}
