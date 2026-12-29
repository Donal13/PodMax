package com.donnydon.podmax.data.feed

import org.json.JSONArray
import org.json.JSONObject

/** A podcast that another podcast recommends in its own feed (podcast:podroll). */
data class RecommendedFeed(val feedUrl: String, /** Often missing. */ val title: String?)

/** How recommendations are stored with their podcast. */
object Recommendations {
    fun encode(feeds: List<RecommendedFeed>): String? {
        if (feeds.isEmpty()) return null
        val arr = JSONArray()
        feeds.forEach { arr.put(JSONObject().put("url", it.feedUrl).putOpt("title", it.title)) }
        return arr.toString()
    }

    fun decode(stored: String?): List<RecommendedFeed> {
        if (stored == null) return emptyList()
        val arr = runCatching { JSONArray(stored) }.getOrNull() ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            RecommendedFeed(o.optString("url").ifBlank { return@mapNotNull null }, o.optString("title").ifBlank { null })
        }
    }
}
