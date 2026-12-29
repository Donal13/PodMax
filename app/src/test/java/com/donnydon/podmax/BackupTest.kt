package com.donnydon.podmax

import com.donnydon.podmax.data.backup.BackupEpisode
import com.donnydon.podmax.data.backup.BackupException
import com.donnydon.podmax.data.backup.BackupFile
import com.donnydon.podmax.data.backup.BackupPodcast
import com.donnydon.podmax.data.backup.BackupSummary
import com.donnydon.podmax.data.backup.matchEpisodes
import com.donnydon.podmax.data.backup.mergeEpisode
import com.donnydon.podmax.data.backup.mergePodcast
import com.donnydon.podmax.data.backup.missingBookmarks
import com.donnydon.podmax.data.db.AutoQueue
import com.donnydon.podmax.data.db.BookmarkEntity
import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.db.PodcastEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

class BackupTest {
    private val full = PodcastEntity(
        feedUrl = "https://www.patreon.com/rss/show?auth=a&b=\"c\"", title = "Zoë's \"Show\"\n☠️", author = "A", description = "<p>D\r\n</p>",
        artworkUrl = "https://a.com/1.jpg", link = "https://a.com", subscribed = true, subscribedAt = 5, latestEpisodeAt = 9,
        playbackSpeed = 1.2f, skipIntroSec = 10, skipOutroSec = 20, autoDownload = true, notifyNewEpisodes = false,
        newestFirst = false, privateFeed = false, username = "me", password = "p\\w", keepDownloads = 0, recommendations = "[]", autoQueue = AutoQueue.AT_TOP,
    )
    private val bare = PodcastEntity(feedUrl = "https://b.com/rss", title = "Bare")
    private val heard = EpisodeEntity(
        podcastId = 0, guid = "g1", title = "One", description = "Notes\u2028here", audioUrl = "https://a.com/1.mp3", mimeType = "audio/mpeg",
        fileSize = 5_000_000_000, durationMs = 60_000, pubDate = 1_700_000_000_000, imageUrl = "i", link = "l", chaptersUrl = "c",
        season = 0, episodeNumber = 3, episodeType = "full", played = true, positionMs = 1234, lastPlayedAt = 1_700_000_100_000,
        isNew = true, starred = true, addedAt = 7, autoDownloaded = true,
    )
    private val bookmarks = listOf(
        BookmarkEntity(episodeId = 0, positionMs = 61_000, note = "That \"idea\"\nagain", createdAt = 1_700_000_050_000),
        BookmarkEntity(episodeId = 0, positionMs = 0, note = "", createdAt = 1_700_000_060_000),
    )
    private val plain = EpisodeEntity(podcastId = 0, guid = "g2", title = "Two", audioUrl = "https://a.com/2.mp3")

    private fun backup(): ByteArray {
        val out = ByteArrayOutputStream()
        BackupFile.Writer(out, createdAt = 42).use {
            it.settings(mapOf("dynamic_color" to false, "skip_back" to 15, "default_speed" to 1.2f, "theme" to "DARK", "stat_listened" to 5_000_000_000))
            it.podcast(BackupPodcast(full, listOf("News", "Zoë's")))
            it.episode(BackupEpisode(heard, queuePosition = 0, current = true, downloaded = true, queuedAutomatically = true, bookmarks = bookmarks))
            it.episode(BackupEpisode(plain))
            it.podcast(BackupPodcast(bare))
            assertEquals(BackupSummary(42, followed = 1, episodes = 2), it.finish())
        }
        return out.toByteArray()
    }

    private fun text(backup: ByteArray) = GZIPInputStream(backup.inputStream()).reader().readText()
    private fun zip(text: String) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(text.toByteArray()) } }.toByteArray()

    private fun problem(file: ByteArray): String = try {
        runBlocking { BackupFile.read(file.inputStream()) }
        fail("should not be readable").toString()
    } catch (e: BackupException) {
        e.message!!
    }

    @Test
    fun bringsEverythingBack() = runBlocking {
        val podcasts = ArrayList<Pair<BackupPodcast, List<BackupEpisode>>>()
        var settings = emptyMap<String, Any>()
        val summary = BackupFile.read(backup().inputStream(), { settings = it }) { p, e -> podcasts += p to e }
        assertEquals(BackupSummary(42, followed = 1, episodes = 2), summary)
        assertEquals(listOf(full, bare), podcasts.map { it.first.podcast })
        assertEquals(listOf(listOf("News", "Zoë's"), emptyList()), podcasts.map { it.first.folders })
        val (one, two) = podcasts[0].second
        assertEquals(heard, one.episode)
        assertEquals(0, one.queuePosition)
        assertTrue(one.current && one.downloaded && one.queuedAutomatically)
        assertEquals(bookmarks, one.bookmarks)
        assertEquals(plain, two.episode)
        assertNull(two.queuePosition)
        assertFalse(two.current || two.downloaded || two.queuedAutomatically)
        assertTrue(two.bookmarks.isEmpty())
        assertTrue(podcasts[1].second.isEmpty())
        assertEquals(false, settings["dynamic_color"])
        assertEquals(15, (settings["skip_back"] as Number).toInt())
        assertEquals(1.2f, (settings["default_speed"] as Number).toFloat())
        assertEquals("DARK", settings["theme"])
        assertEquals(5_000_000_000, (settings["stat_listened"] as Number).toLong())
    }

    @Test
    fun refusesIncompleteBackups() {
        val file = backup()
        for (size in listOf(file.size / 2, file.size - 9, file.size - 1)) {
            assertTrue(problem(file.copyOf(size)).contains("incomplete"))
        }
        val flipped = file.copyOf().also { it[file.size / 2] = (it[file.size / 2] + 1).toByte() }
        assertTrue(problem(flipped).contains("incomplete"))
        val lines = text(file).trim().lines()
        assertTrue(problem(zip(lines.dropLast(1).joinToString("\n"))).contains("incomplete"))
        assertTrue(problem(zip((lines.take(3) + lines.drop(4)).joinToString("\n"))).contains("incomplete"))
        assertTrue(problem(zip(lines[0] + "\ngarbage")).contains("incomplete"))
    }

    @Test
    fun refusesOtherFiles() {
        for (file in listOf(ByteArray(0), "<opml/>".toByteArray(), zip(""), zip("hello"), zip("{\"type\":\"other\"}"))) {
            assertTrue(problem(file).contains("isn't a PodMax backup"))
        }
        assertTrue(problem(zip(text(backup()).replace("\"format\":1", "\"format\":2"))).contains("newer version"))
    }

    @Test
    fun skipsWhatItDoesNotKnow() = runBlocking {
        val lines = text(backup()).trim().lines().toMutableList()
        lines.add(2, "{\"type\":\"something\",\"at\":5}")
        lines[1] = lines[1].replaceFirst("{", "{\"later\":[1,2],")
        assertEquals(2, BackupFile.read(zip(lines.joinToString("\n")).inputStream()).episodes)
    }

    @Test
    fun readsBackupsFromBeforeFolders() = runBlocking {
        val old = text(backup()).replace(Regex(",\"(autoQueue|queuedAutomatically)\":(\\d|true)|,\"(folders|bookmarks)\":\\[.*?]"), "")
        assertFalse(listOf("autoQueue", "queuedAutomatically", "folders", "bookmarks").any { it in old })
        val podcasts = ArrayList<Pair<BackupPodcast, List<BackupEpisode>>>()
        BackupFile.read(zip(old).inputStream()) { p, e -> podcasts += p to e }
        assertEquals(full.copy(autoQueue = AutoQueue.OFF), podcasts[0].first.podcast)
        assertTrue(podcasts[0].first.folders.isEmpty())
        assertTrue(podcasts[0].second[0].bookmarks.isEmpty())
    }

    // ---- Merging -----------------------------------------------------------------------------

    private fun state(played: Boolean = false, position: Long = 0, at: Long = 0, starred: Boolean = false, new: Boolean = false) =
        plain.copy(id = 7, podcastId = 3, played = played, positionMs = position, lastPlayedAt = at, starred = starred, isNew = new)

    @Test
    fun latestListeningCounts() {
        val merged = mergeEpisode(state(position = 100, at = 10), state(position = 50, at = 20))
        assertEquals(50, merged.positionMs)
        assertEquals(20, merged.lastPlayedAt)
        assertEquals(100, mergeEpisode(state(position = 100, at = 20), state(played = true, at = 10)).positionMs)
        assertTrue(mergeEpisode(state(position = 100, at = 10), state(played = true, at = 20)).played)
        assertEquals(500, mergeEpisode(state(), state(position = 500, at = 10)).positionMs)
    }

    @Test
    fun keepsWhatWasDoneOnThePhone() {
        // Marked as played by hand, or after clearing the history.
        assertTrue(mergeEpisode(state(played = true), state(position = 500, at = 10)).played)
        assertTrue(mergeEpisode(state(played = true, at = 10), state(position = 500, at = 10)).played)
        assertTrue(mergeEpisode(state(), state(played = true)).played)
        assertTrue(mergeEpisode(state(starred = true), state()).starred)
        assertTrue(mergeEpisode(state(), state(starred = true)).starred)
        assertTrue(mergeEpisode(state(new = true), state()).isNew)
        assertFalse(mergeEpisode(state(new = true), state(played = true, at = 5)).isNew)
        val downloaded = state().copy(downloadState = 3, downloadPath = "/x", audioUrl = "https://new")
        assertEquals(downloaded, mergeEpisode(downloaded, state()))
    }

    @Test
    fun podcastSettingsComeAlongWhenAsked() {
        val phone = PodcastEntity(id = 3, feedUrl = full.feedUrl, title = "T", subscribed = true, subscribedAt = 1, playbackSpeed = 2f, etag = "e")
        val kept = mergePodcast(phone, full, withSettings = false)
        assertEquals(2f, kept.playbackSpeed)
        assertEquals("me", kept.username)
        val taken = mergePodcast(phone, full, withSettings = true)
        assertEquals(1.2f, taken.playbackSpeed)
        assertEquals(AutoQueue.OFF, kept.autoQueue)
        assertEquals(AutoQueue.AT_TOP, taken.autoQueue)
        assertEquals(3, taken.id)
        assertEquals(1, taken.subscribedAt)
        assertEquals("e", taken.etag)
        val looked = mergePodcast(phone.copy(subscribed = false), full, withSettings = false)
        assertTrue(looked.subscribed && looked.autoDownload)
        assertTrue(mergePodcast(phone, bare, withSettings = true).subscribed)
        assertEquals("mine", mergePodcast(phone.copy(username = "mine", password = "x"), full, true).username)
    }

    @Test
    fun addsOnlyMissingBookmarks() {
        // The note was changed on the phone since the backup.
        val phone = listOf(bookmarks[0].copy(id = 4, episodeId = 7, note = "Changed"))
        assertEquals(listOf(bookmarks[1]), missingBookmarks(phone, bookmarks))
        assertEquals(bookmarks, missingBookmarks(emptyList(), bookmarks + bookmarks))
        assertTrue(missingBookmarks(phone, emptyList()).isEmpty())
    }

    @Test
    fun findsEpisodesOnThePhone() {
        fun signed(id: Long, n: Int, token: String) =
            EpisodeEntity(id, 3, "https://cdn/$n.mp3?t=$token", "Ep $n", audioUrl = "https://cdn/$n.mp3?t=later$token")
        val phone = listOf(signed(1, 1, "a"), signed(2, 2, "a"), EpisodeEntity(3, 3, "g3", "Three", audioUrl = "x"))
        val backup = listOf(signed(0, 1, "b"), EpisodeEntity(0, 0, "g3", "Three", audioUrl = "y"), EpisodeEntity(0, 0, "g4", "Four", audioUrl = "z"))
            .map { BackupEpisode(it) }
        assertEquals(listOf(1L, 3L, null), matchEpisodes(phone, backup, otherAddress = false).map { it.second?.id })
        val renumbered = listOf(BackupEpisode(EpisodeEntity(0, 0, "other", "three", audioUrl = "y")))
        assertNull(matchEpisodes(phone, renumbered, otherAddress = false).single().second)
        assertEquals(3L, matchEpisodes(phone, renumbered, otherAddress = true).single().second?.id)
    }
}
