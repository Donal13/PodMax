package com.donnydon.podmax.data.backup

import com.donnydon.podmax.data.db.AutoQueue
import com.donnydon.podmax.data.db.BookmarkEntity
import com.donnydon.podmax.data.db.DownloadState
import com.donnydon.podmax.data.db.EpisodeEntity
import com.donnydon.podmax.data.db.PodcastEntity
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** What a backup holds, for the listener to check before restoring it. */
data class BackupSummary(val createdAt: Long, val followed: Int, val episodes: Int)

class BackupException(message: String) : Exception(message)

/** A podcast in a backup, with the names of the folders it's in. */
class BackupPodcast(val podcast: PodcastEntity, val folders: List<String> = emptyList())

/** An episode in a backup. Its ids mean nothing on another phone and are 0. */
class BackupEpisode(
    val episode: EpisodeEntity,
    /** Place in Up Next, or null. */
    val queuePosition: Int? = null,
    /** The episode in the player. */
    val current: Boolean = false,
    /** Was downloaded. The audio itself isn't in the backup. */
    val downloaded: Boolean = false,
    /** In Up Next because its podcast adds new episodes by itself. */
    val queuedAutomatically: Boolean = false,
    /** Their ids are 0. */
    val bookmarks: List<BookmarkEntity> = emptyList(),
)

/**
 * The backup format: gzipped text with one JSON object per line. First a header, then the settings,
 * each podcast followed by its episodes, and an end line with counts, which shows that the file is
 * complete. Values left at their default are left out, and unknown lines and fields are skipped,
 * so small additions don't need a new [FORMAT].
 */
internal object BackupFile {
    const val FORMAT = 1

    private const val TYPE = "type"
    private const val HEADER = "podmax-backup"
    private const val SETTINGS = "settings"
    private const val PODCAST = "podcast"
    private const val EPISODE = "episode"
    private const val END = "end"

    class Writer(output: OutputStream, private val createdAt: Long) : AutoCloseable {
        private val out = GZIPOutputStream(output).bufferedWriter()
        private var podcasts = 0
        private var followed = 0
        private var episodes = 0

        init {
            line(JSONObject().put(TYPE, HEADER).put("format", FORMAT).put("createdAt", createdAt))
        }

        fun settings(values: Map<String, Any>) {
            val o = JSONObject()
            values.forEach { (name, value) -> o.put(name, if (value is Float) value.toDouble() else value) }
            line(JSONObject().put(TYPE, SETTINGS).put("values", o))
        }

        fun podcast(p: BackupPodcast) {
            line(json(p).put(TYPE, PODCAST))
            podcasts++
            if (p.podcast.subscribed) followed++
        }

        fun episode(e: BackupEpisode) {
            line(json(e).put(TYPE, EPISODE))
            episodes++
        }

        /** Marks the backup as complete. */
        fun finish(): BackupSummary {
            line(JSONObject().put(TYPE, END).put("podcasts", podcasts).put("episodes", episodes))
            return BackupSummary(createdAt, followed, episodes)
        }

        private fun line(o: JSONObject) {
            out.write(o.toString())
            out.write("\n")
        }

        override fun close() = out.close()
    }

    /**
     * Reads a backup to its end, handing over each podcast with its episodes.
     * Throws a [BackupException] with a message for the listener if the file is no good.
     */
    suspend fun read(
        input: InputStream,
        onSettings: suspend (Map<String, Any>) -> Unit = {},
        onPodcast: suspend (BackupPodcast, List<BackupEpisode>) -> Unit = { _, _ -> },
    ): BackupSummary {
        val unzipped = try {
            GZIPInputStream(input)
        } catch (e: IOException) {
            throw BackupException(NOT_A_BACKUP)
        }
        var started = false
        try {
            unzipped.bufferedReader().use { reader ->
                val header = JSONObject(reader.readLine().orEmpty())
                if (header.optString(TYPE) != HEADER) throw BackupException(NOT_A_BACKUP)
                if (header.optInt("format") > FORMAT) {
                    throw BackupException("This backup was made by a newer version of PodMax. Update the app first.")
                }
                started = true
                var podcasts = 0
                var followed = 0
                var episodes = 0
                var podcast: BackupPodcast? = null
                var its = ArrayList<BackupEpisode>()
                suspend fun handOver() {
                    podcast?.let { onPodcast(it, its) }
                    podcast = null
                    its = ArrayList()
                }
                var summary: BackupSummary? = null
                while (summary == null) {
                    val o = JSONObject(reader.readLine() ?: throw BackupException(DAMAGED))
                    when (o.optString(TYPE)) {
                        SETTINGS -> onSettings(o.getJSONObject("values").let { v -> v.keys().asSequence().associateWith { v.get(it) } })
                        PODCAST -> {
                            handOver()
                            podcast = podcast(o).also { if (it.podcast.subscribed) followed++ }
                            podcasts++
                        }
                        EPISODE -> {
                            its += episode(o)
                            episodes++
                        }
                        END -> {
                            if (o.optInt("podcasts") != podcasts || o.optInt("episodes") != episodes) throw BackupException(DAMAGED)
                            // Reading to the very end also checks the file's checksum.
                            if (reader.readLine() != null) throw BackupException(DAMAGED)
                            handOver()
                            summary = BackupSummary(header.optLong("createdAt"), followed, episodes)
                        }
                    }
                }
                return summary
            }
        } catch (e: JSONException) {
            throw BackupException(if (started) DAMAGED else NOT_A_BACKUP)
        } catch (e: IOException) {
            // Cut off, or the checksum is wrong.
            throw BackupException(DAMAGED)
        }
    }

    private const val NOT_A_BACKUP = "That file isn't a PodMax backup."
    private const val DAMAGED = "This backup is incomplete or damaged, so nothing was restored."

    // ---- Podcasts and episodes ---------------------------------------------------------------

    private fun json(b: BackupPodcast) = JSONObject().apply {
        val p = b.podcast
        put("feedUrl", p.feedUrl)
        put("title", p.title)
        text("author", p.author)
        text("description", p.description)
        text("artworkUrl", p.artworkUrl)
        text("link", p.link)
        flag("subscribed", p.subscribed)
        number("subscribedAt", p.subscribedAt)
        number("latestEpisodeAt", p.latestEpisodeAt)
        p.playbackSpeed?.let { put("playbackSpeed", it.toDouble()) }
        number("skipIntroSec", p.skipIntroSec.toLong())
        number("skipOutroSec", p.skipOutroSec.toLong())
        flag("autoDownload", p.autoDownload)
        flag("notifyNewEpisodes", p.notifyNewEpisodes, default = true)
        flag("newestFirst", p.newestFirst, default = true)
        p.privateFeed?.let { put("privateFeed", it) }
        text("username", p.username)
        text("password", p.password)
        p.keepDownloads?.let { put("keepDownloads", it) }
        text("recommendations", p.recommendations)
        number("autoQueue", p.autoQueue.toLong())
        if (b.folders.isNotEmpty()) put("folders", JSONArray(b.folders))
    }

    private fun podcast(o: JSONObject) = BackupPodcast(podcastEntity(o), o.optJSONArray("folders").orEmpty { getString(it) })

    private fun podcastEntity(o: JSONObject) = PodcastEntity(
        feedUrl = o.getString("feedUrl"),
        title = o.getString("title"),
        author = o.text("author").orEmpty(),
        description = o.text("description").orEmpty(),
        artworkUrl = o.text("artworkUrl"),
        link = o.text("link"),
        subscribed = o.optBoolean("subscribed"),
        subscribedAt = o.optLong("subscribedAt"),
        latestEpisodeAt = o.optLong("latestEpisodeAt"),
        playbackSpeed = if (o.has("playbackSpeed")) o.getDouble("playbackSpeed").toFloat().coerceIn(0.5f, 3f) else null,
        skipIntroSec = o.optInt("skipIntroSec").coerceAtLeast(0),
        skipOutroSec = o.optInt("skipOutroSec").coerceAtLeast(0),
        autoDownload = o.optBoolean("autoDownload"),
        notifyNewEpisodes = o.optBoolean("notifyNewEpisodes", true),
        newestFirst = o.optBoolean("newestFirst", true),
        privateFeed = if (o.has("privateFeed")) o.getBoolean("privateFeed") else null,
        username = o.text("username"),
        password = o.text("password"),
        keepDownloads = if (o.has("keepDownloads")) o.getInt("keepDownloads").coerceAtLeast(0) else null,
        recommendations = o.text("recommendations"),
        autoQueue = o.optInt("autoQueue").takeIf { it in AutoQueue.OFF..AutoQueue.AT_TOP } ?: AutoQueue.OFF,
    )

    private fun json(b: BackupEpisode) = JSONObject().apply {
        val e = b.episode
        put("guid", e.guid)
        put("title", e.title)
        text("description", e.description)
        put("audioUrl", e.audioUrl)
        text("mimeType", e.mimeType)
        number("fileSize", e.fileSize)
        number("durationMs", e.durationMs)
        number("pubDate", e.pubDate)
        text("imageUrl", e.imageUrl)
        text("link", e.link)
        text("chaptersUrl", e.chaptersUrl)
        e.season?.let { put("season", it) }
        e.episodeNumber?.let { put("episodeNumber", it) }
        text("episodeType", e.episodeType)
        flag("played", e.played)
        number("positionMs", e.positionMs)
        number("lastPlayedAt", e.lastPlayedAt)
        flag("isNew", e.isNew)
        flag("starred", e.starred)
        number("addedAt", e.addedAt)
        flag("downloaded", b.downloaded)
        flag("autoDownloaded", b.downloaded && e.autoDownloaded)
        b.queuePosition?.let { put("queue", it) }
        flag("queuedAutomatically", b.queuedAutomatically)
        if (b.bookmarks.isNotEmpty()) {
            put("bookmarks", JSONArray(b.bookmarks.map { m ->
                JSONObject().apply {
                    put("positionMs", m.positionMs)
                    text("note", m.note)
                    number("createdAt", m.createdAt)
                }
            }))
        }
        flag("current", b.current)
    }

    private fun episode(o: JSONObject) = BackupEpisode(
        EpisodeEntity(
            podcastId = 0,
            guid = o.getString("guid"),
            title = o.getString("title"),
            description = o.text("description").orEmpty(),
            audioUrl = o.getString("audioUrl"),
            mimeType = o.text("mimeType"),
            fileSize = o.optLong("fileSize"),
            durationMs = o.optLong("durationMs").coerceAtLeast(0),
            pubDate = o.optLong("pubDate"),
            imageUrl = o.text("imageUrl"),
            link = o.text("link"),
            chaptersUrl = o.text("chaptersUrl"),
            season = if (o.has("season")) o.getInt("season") else null,
            episodeNumber = if (o.has("episodeNumber")) o.getInt("episodeNumber") else null,
            episodeType = o.text("episodeType"),
            played = o.optBoolean("played"),
            positionMs = o.optLong("positionMs").coerceAtLeast(0),
            lastPlayedAt = o.optLong("lastPlayedAt"),
            isNew = o.optBoolean("isNew"),
            starred = o.optBoolean("starred"),
            downloadState = DownloadState.NONE,
            addedAt = o.optLong("addedAt"),
            autoDownloaded = o.optBoolean("autoDownloaded"),
        ),
        queuePosition = if (o.has("queue")) o.getInt("queue") else null,
        current = o.optBoolean("current"),
        downloaded = o.optBoolean("downloaded"),
        queuedAutomatically = o.optBoolean("queuedAutomatically"),
        bookmarks = o.optJSONArray("bookmarks").orEmpty { i ->
            val m = getJSONObject(i)
            BookmarkEntity(
                episodeId = 0,
                positionMs = m.getLong("positionMs").coerceAtLeast(0),
                note = m.text("note").orEmpty(),
                createdAt = m.optLong("createdAt"),
            )
        },
    )

    private fun <T> JSONArray?.orEmpty(item: JSONArray.(Int) -> T): List<T> =
        if (this == null) emptyList() else List(length()) { item(it) }

    private fun JSONObject.text(name: String, value: String?) {
        if (!value.isNullOrEmpty()) put(name, value)
    }

    private fun JSONObject.number(name: String, value: Long) {
        if (value != 0L) put(name, value)
    }

    private fun JSONObject.flag(name: String, value: Boolean, default: Boolean = false) {
        if (value != default) put(name, value)
    }

    private fun JSONObject.text(name: String): String? = if (has(name)) getString(name) else null
}
