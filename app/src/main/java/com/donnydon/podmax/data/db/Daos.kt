package com.donnydon.podmax.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

private const val EPISODE_ITEM_SELECT = """
    SELECT e.*, p.title AS podcastTitle, p.artworkUrl AS podcastArtwork,
        EXISTS(SELECT 1 FROM queue q WHERE q.episodeId = e.id) AS inQueue
    FROM episodes e JOIN podcasts p ON p.id = e.podcastId
"""

@Dao
interface PodcastDao {
    @Query(
        """
        SELECT p.*,
            (SELECT COUNT(*) FROM episodes e WHERE e.podcastId = p.id AND e.isNew = 1 AND e.played = 0) AS newCount,
            (SELECT COUNT(*) FROM episodes e WHERE e.podcastId = p.id) AS episodeCount
        FROM podcasts p WHERE p.subscribed = 1
        """
    )
    fun observeSubscriptions(): Flow<List<PodcastWithCounts>>

    @Query("SELECT * FROM podcasts WHERE subscribed = 1 ORDER BY title COLLATE NOCASE")
    suspend fun subscriptions(): List<PodcastEntity>

    /** Podcasts that are followed or have episodes the listener did something with. */
    @Query(
        """
        SELECT * FROM podcasts WHERE subscribed = 1 OR id IN (
            SELECT podcastId FROM episodes
            WHERE positionMs > 0 OR played = 1 OR lastPlayedAt > 0 OR starred = 1 OR downloadState = 3
               OR id IN (SELECT episodeId FROM queue) OR id IN (SELECT episodeId FROM bookmarks) OR id = :currentEpisodeId
        )
        ORDER BY title COLLATE NOCASE
        """
    )
    suspend fun toBackUp(currentEpisodeId: Long): List<PodcastEntity>

    @Query("SELECT * FROM podcasts WHERE id = :id")
    fun observe(id: Long): Flow<PodcastEntity?>

    @Query("SELECT * FROM podcasts WHERE id = :id")
    suspend fun get(id: Long): PodcastEntity?

    @Query("SELECT * FROM podcasts WHERE feedUrl = :feedUrl")
    suspend fun getByFeedUrl(feedUrl: String): PodcastEntity?

    @Query("SELECT feedUrl FROM podcasts WHERE subscribed = 1")
    fun observeSubscribedFeedUrls(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(podcast: PodcastEntity): Long

    @Update
    suspend fun update(podcast: PodcastEntity)

    @Query("UPDATE podcasts SET autoQueue = 0")
    suspend fun clearAutoQueue()

    @Query("UPDATE podcasts SET lastRefreshAt = :now, feedErrorCode = 0, feedErrorSince = 0 WHERE id = :id")
    suspend fun setRefreshed(id: Long, now: Long)

    @Query("SELECT * FROM podcasts WHERE username IS NOT NULL")
    fun observeWithLogin(): Flow<List<PodcastEntity>>

    /** Records a failed refresh, keeping the time of the first failure in a row. */
    @Query(
        """
        UPDATE podcasts SET feedErrorCode = :code,
            feedErrorSince = CASE WHEN feedErrorSince = 0 THEN :now ELSE feedErrorSince END
        WHERE id = :id
        """
    )
    suspend fun setFeedError(id: Long, code: Int, now: Long)

    @Query("DELETE FROM podcasts WHERE id = :id")
    suspend fun delete(id: Long)

    /** Removes previewed-but-never-subscribed podcasts nobody is listening to. */
    @Query(
        """
        DELETE FROM podcasts WHERE subscribed = 0 AND id NOT IN (
            SELECT podcastId FROM episodes
            WHERE positionMs > 0 OR played = 1 OR starred = 1 OR downloadState != 0
               OR id IN (SELECT episodeId FROM queue) OR id IN (SELECT episodeId FROM bookmarks) OR id = :keepEpisodeId
        )
        """
    )
    suspend fun deleteStalePreviews(keepEpisodeId: Long)
}

@Dao
interface EpisodeDao {
    @Query("$EPISODE_ITEM_SELECT WHERE e.id = :id")
    fun observeItem(id: Long): Flow<EpisodeItem?>

    @Query("$EPISODE_ITEM_SELECT WHERE e.id = :id")
    suspend fun item(id: Long): EpisodeItem?

    @Query("SELECT * FROM episodes WHERE id = :id")
    suspend fun get(id: Long): EpisodeEntity?

    @Query("$EPISODE_ITEM_SELECT WHERE e.podcastId = :podcastId ORDER BY e.pubDate DESC")
    fun observeForPodcast(podcastId: Long): Flow<List<EpisodeItem>>

    @Query("$EPISODE_ITEM_SELECT WHERE e.podcastId = :podcastId ORDER BY e.pubDate DESC LIMIT :limit")
    suspend fun forPodcast(podcastId: Long, limit: Int): List<EpisodeItem>

    @Query("$EPISODE_ITEM_SELECT WHERE p.subscribed = 1 ORDER BY e.pubDate DESC LIMIT :limit")
    fun observeLatest(limit: Int): Flow<List<EpisodeItem>>

    @Query("$EPISODE_ITEM_SELECT WHERE p.subscribed = 1 ORDER BY e.pubDate DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<EpisodeItem>

    @Query("$EPISODE_ITEM_SELECT WHERE e.starred = 1 ORDER BY e.pubDate DESC")
    fun observeStarred(): Flow<List<EpisodeItem>>

    @Query("$EPISODE_ITEM_SELECT WHERE e.played = 0 AND e.positionMs > 0 ORDER BY e.lastPlayedAt DESC")
    fun observeInProgress(): Flow<List<EpisodeItem>>

    @Query("$EPISODE_ITEM_SELECT WHERE e.downloadState != 0 ORDER BY e.downloadState = 3, e.pubDate DESC")
    fun observeDownloads(): Flow<List<EpisodeItem>>

    @Query("$EPISODE_ITEM_SELECT WHERE e.downloadState = 3 ORDER BY e.pubDate DESC")
    suspend fun downloaded(): List<EpisodeItem>

    @Query("$EPISODE_ITEM_SELECT WHERE e.lastPlayedAt > 0 ORDER BY e.lastPlayedAt DESC LIMIT 300")
    fun observeHistory(): Flow<List<EpisodeItem>>

    @Query(
        """
        $EPISODE_ITEM_SELECT JOIN queue q2 ON q2.episodeId = e.id ORDER BY q2.position
        """
    )
    fun observeQueue(): Flow<List<EpisodeItem>>

    @Query(
        """
        $EPISODE_ITEM_SELECT JOIN queue q2 ON q2.episodeId = e.id ORDER BY q2.position
        """
    )
    suspend fun queue(): List<EpisodeItem>

    /**
     * Finds an episode from Apple's directory. For many shows Apple has its own guid instead of the
     * feed's, so failing that it's the episode with the same title, published closest to [pubDate].
     */
    @Query(
        "SELECT id FROM episodes WHERE podcastId = :podcastId AND (guid = :guid OR title = :title) " +
            "ORDER BY guid = :guid DESC, ABS(pubDate - :pubDate) LIMIT 1"
    )
    suspend fun find(podcastId: Long, guid: String, title: String, pubDate: Long): Long?

    @Query("SELECT * FROM episodes WHERE podcastId = :podcastId")
    suspend fun allForPodcast(podcastId: Long): List<EpisodeEntity>

    /** Episodes that differ from what the feed alone would bring back. */
    @Query(
        """
        SELECT * FROM episodes WHERE podcastId = :podcastId AND (
            positionMs > 0 OR played = 1 OR lastPlayedAt > 0 OR starred = 1 OR isNew = 1 OR downloadState = 3
            OR id IN (SELECT episodeId FROM queue) OR id IN (SELECT episodeId FROM bookmarks) OR id = :currentEpisodeId
        )
        ORDER BY pubDate DESC
        """
    )
    suspend fun toBackUp(podcastId: Long, currentEpisodeId: Long): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE podcastId = :podcastId AND downloadPath IS NOT NULL")
    suspend fun withFilesForPodcast(podcastId: Long): List<EpisodeEntity>

    @Query("SELECT * FROM episodes WHERE played = 1 AND downloadState = 3")
    suspend fun playedDownloads(): List<EpisodeEntity>

    @Query("SELECT id FROM episodes WHERE starred = 1 AND id IN (:ids)")
    suspend fun starredAmong(ids: List<Long>): List<Long>

    /** Every finished or pending download, with what automatic clean-up has to respect. */
    @Query(
        """
        SELECT e.id, e.podcastId, e.pubDate, e.played, e.downloadedBytes AS bytes,
            e.autoDownloaded AS automatic, e.downloadState = 3 AS done,
            (e.starred = 1 OR (e.played = 0 AND e.positionMs > 0) OR e.id = :currentEpisodeId
                OR EXISTS(SELECT 1 FROM queue q WHERE q.episodeId = e.id AND q.automatic = 0)) AS protected,
            p.keepDownloads AS keepDownloads
        FROM episodes e JOIN podcasts p ON p.id = e.podcastId
        WHERE e.downloadState IN (1, 2, 3)
        """
    )
    suspend fun storedDownloads(currentEpisodeId: Long): List<StoredDownload>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(episodes: List<EpisodeEntity>): List<Long>

    @Update
    suspend fun updateAll(episodes: List<EpisodeEntity>)

    @Query("UPDATE episodes SET positionMs = :positionMs, lastPlayedAt = :now WHERE id = :id")
    suspend fun savePosition(id: Long, positionMs: Long, now: Long)

    @Query("UPDATE episodes SET durationMs = :durationMs WHERE id = :id AND durationMs != :durationMs")
    suspend fun saveDuration(id: Long, durationMs: Long)

    @Query("UPDATE episodes SET played = :played, positionMs = 0, isNew = 0 WHERE id IN (:ids)")
    suspend fun setPlayed(ids: List<Long>, played: Boolean)

    @Query("UPDATE episodes SET played = 1, positionMs = 0, isNew = 0 WHERE podcastId = :podcastId")
    suspend fun markAllPlayed(podcastId: Long)

    @Query("UPDATE episodes SET isNew = 0 WHERE id = :id")
    suspend fun clearNew(id: Long)

    @Query("UPDATE episodes SET isNew = 0 WHERE podcastId = :podcastId")
    suspend fun clearNewForPodcast(podcastId: Long)

    @Query("UPDATE episodes SET starred = :starred WHERE id = :id")
    suspend fun setStarred(id: Long, starred: Boolean)

    @Query("UPDATE episodes SET lastPlayedAt = 0")
    suspend fun clearHistory()

    @Query(
        """
        UPDATE episodes SET downloadState = 1, downloadedBytes = 0, downloadPath = NULL,
            autoDownloaded = :automatic, downloadedAt = 0
        WHERE id = :id
        """
    )
    suspend fun setDownloadQueued(id: Long, automatic: Boolean)

    @Query(
        """
        UPDATE episodes SET downloadState = 0, downloadedBytes = 0, downloadPath = NULL,
            autoDownloaded = 0, downloadedAt = 0
        WHERE id IN (:ids)
        """
    )
    suspend fun clearDownloads(ids: List<Long>)

    /** Forgets every download, finished or not. */
    @Query(
        """
        UPDATE episodes SET downloadState = 0, downloadedBytes = 0, downloadPath = NULL,
            autoDownloaded = 0, downloadedAt = 0
        WHERE downloadState != 0 OR downloadPath IS NOT NULL
        """
    )
    suspend fun clearAllDownloads()

    /** Progress update that does nothing once the download was cancelled or deleted. */
    @Query("UPDATE episodes SET downloadState = 2, downloadedBytes = :bytes WHERE id = :id AND downloadState IN (1, 2)")
    suspend fun updateProgressIfActive(id: Long, bytes: Long): Int

    @Query("UPDATE episodes SET downloadState = :state, downloadedBytes = :bytes, downloadPath = :path, downloadedAt = :now WHERE id = :id AND downloadState IN (1, 2)")
    suspend fun finishIfActive(id: Long, state: Int, bytes: Long, path: String?, now: Long): Int

    @Query("UPDATE episodes SET fileSize = :size WHERE id = :id")
    suspend fun setFileSize(id: Long, size: Long)
}

@Dao
interface QueueDao {
    @Query("SELECT * FROM queue ORDER BY position")
    suspend fun all(): List<QueueEntity>

    @Query("SELECT episodeId FROM queue ORDER BY position LIMIT 1")
    suspend fun first(): Long?

    @Query("SELECT COUNT(*) FROM queue")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(items: List<QueueEntity>)

    @Query("DELETE FROM queue WHERE episodeId = :episodeId")
    suspend fun remove(episodeId: Long)

    @Query("DELETE FROM queue")
    suspend fun clear()

    /** Rewrites the queue in one go, so changes made at the same time don't undo each other. */
    @Transaction
    suspend fun edit(change: (List<QueueEntity>) -> List<QueueEntity>) {
        val changed = change(all())
        clear()
        upsert(changed.mapIndexed { i, e -> e.copy(position = i) })
    }
}

@Dao
interface FolderDao {
    @Query(
        "SELECT f.* FROM folders f JOIN podcasts p ON p.id = f.podcastId WHERE p.subscribed = 1 " +
            "ORDER BY f.name COLLATE NOCASE, p.title COLLATE NOCASE"
    )
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT DISTINCT name FROM folders")
    suspend fun names(): List<String>

    @Query("SELECT name FROM folders WHERE podcastId = :podcastId ORDER BY name COLLATE NOCASE")
    suspend fun forPodcast(podcastId: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entries: List<FolderEntity>)

    @Query("DELETE FROM folders WHERE name = :name")
    suspend fun delete(name: String)

    @Query("DELETE FROM folders WHERE podcastId = :podcastId")
    suspend fun removePodcast(podcastId: Long)

    /** Saves a folder, which was called [oldName] before or is new. */
    @Transaction
    suspend fun save(oldName: String?, name: String, podcastIds: Collection<Long>) {
        oldName?.let { delete(it) }
        insertAll(podcastIds.map { FolderEntity(name, it) })
    }

    @Transaction
    suspend fun setForPodcast(podcastId: Long, names: Collection<String>) {
        removePodcast(podcastId)
        insertAll(names.map { FolderEntity(it, podcastId) })
    }
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE episodeId = :episodeId ORDER BY positionMs")
    fun observeForEpisode(episodeId: Long): Flow<List<BookmarkEntity>>

    @Query(
        """
        SELECT b.*, e.title AS episodeTitle, p.title AS podcastTitle, COALESCE(e.imageUrl, p.artworkUrl) AS artwork
        FROM bookmarks b JOIN episodes e ON e.id = b.episodeId JOIN podcasts p ON p.id = e.podcastId
        ORDER BY b.createdAt DESC
        """
    )
    fun observeAll(): Flow<List<BookmarkItem>>

    @Query("SELECT b.* FROM bookmarks b JOIN episodes e ON e.id = b.episodeId WHERE e.podcastId = :podcastId ORDER BY b.positionMs")
    suspend fun forPodcast(podcastId: Long): List<BookmarkEntity>

    @Insert
    suspend fun insertAll(bookmarks: List<BookmarkEntity>)

    @Query("UPDATE bookmarks SET note = :note WHERE id = :id")
    suspend fun setNote(id: Long, note: String)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)
}
