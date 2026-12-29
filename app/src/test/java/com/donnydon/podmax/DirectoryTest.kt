package com.donnydon.podmax

import com.donnydon.podmax.data.search.Category
import com.donnydon.podmax.data.search.Countries
import com.donnydon.podmax.data.search.DirectoryJson
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryTest {
    @Test
    fun readsPodcasts() {
        val json = JSONObject(
            """
            {"resultCount":4,"results":[
              {"collectionId":1,"collectionName":"One","artistName":"A","feedUrl":"https://a.com/rss",
               "artworkUrl100":"https://a.com/100.jpg","artworkUrl600":"https://a.com/600.jpg","primaryGenreName":"History"},
              {"collectionId":2,"collectionName":"Subscribers only","artistName":"B"},
              {"collectionId":3,"collectionName":"One again","feedUrl":"https://a.com/rss"},
              {"collectionId":4,"trackName":"Four","artistName":null,"feedUrl":"https://d.com/rss","artworkUrl100":"https://d.com/100.jpg"}
            ]}
            """
        )
        val podcasts = DirectoryJson.podcasts(json)
        assertEquals(listOf("One", "Four"), podcasts.map { it.title })
        assertEquals("https://a.com/600.jpg", podcasts[0].artworkUrl)
        assertEquals("History", podcasts[0].genre)
        assertEquals("", podcasts[1].author)
        assertEquals("https://d.com/100.jpg", podcasts[1].artworkUrl)
        assertNull(podcasts[1].genre)
        assertEquals(setOf("1", "3", "4"), DirectoryJson.podcastsById(json).keys)
    }

    @Test
    fun readsEpisodes() {
        val episodes = DirectoryJson.episodes(
            JSONObject(
                """
                {"results":[
                  {"trackName":"Ep","collectionName":"Show","feedUrl":"https://a.com/rss","episodeGuid":" g1 ",
                   "releaseDate":"2024-05-01T10:00:00Z","trackTimeMillis":90000,"artworkUrl600":"https://a.com/1.jpg"},
                  {"trackName":"Same","collectionName":"Show","feedUrl":"https://a.com/rss","episodeGuid":"g1"},
                  {"trackName":"No guid","collectionName":"Show","feedUrl":"https://a.com/rss"},
                  {"trackName":"Bare","collectionName":"Show","feedUrl":"https://a.com/rss","episodeGuid":"g2"}
                ]}
                """
            )
        )
        assertEquals(listOf("g1", "g2"), episodes.map { it.guid })
        assertEquals(1714557600000, episodes[0].pubDate)
        assertEquals(90000, episodes[0].durationMs)
        assertEquals(0, episodes[1].pubDate)
        assertEquals(0, episodes[1].durationMs)
    }

    @Test
    fun readsBothChartFormats() {
        assertEquals(
            listOf("10", "20"),
            DirectoryJson.chartIds(JSONObject("""{"feed":{"results":[{"id":"10"},{"id":"20"},{"id":"10"}]}}""")),
        )
        fun entry(id: Int) = """{"id":{"label":"x","attributes":{"im:id":"$id"}}}"""
        assertEquals(
            listOf("1", "2"),
            DirectoryJson.legacyChartIds(JSONObject("""{"feed":{"entry":[${entry(1)},${entry(2)}]}}""")),
        )
        assertEquals(listOf("1"), DirectoryJson.legacyChartIds(JSONObject("""{"feed":{"entry":${entry(1)}}}""")))
        assertTrue(DirectoryJson.legacyChartIds(JSONObject("""{"feed":{"title":{}}}""")).isEmpty())
        assertTrue(DirectoryJson.chartIds(JSONObject("{}")).isEmpty())
    }

    @Test
    fun choosesACountry() {
        assertEquals("ie", Countries.resolve("ie", phoneRegion = "GB"))
        assertEquals("gb", Countries.resolve(null, phoneRegion = "GB"))
        assertEquals("us", Countries.resolve(null, phoneRegion = "AQ")) // Apple has no charts there
        assertEquals("us", Countries.resolve(null, phoneRegion = ""))
        assertEquals(Countries.all.size, Countries.all.toSet().size)
        assertTrue(Countries.all.all { it.matches(Regex("[a-z]{2}")) })
    }

    @Test
    fun categoriesAreDistinct() {
        assertEquals(Category.entries.size, Category.entries.map { it.id }.toSet().size)
        assertEquals(Category.entries.map { it.label }.sortedBy { it.lowercase() }, Category.entries.map { it.label })
    }
}
