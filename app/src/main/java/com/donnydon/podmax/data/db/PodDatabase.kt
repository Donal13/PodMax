package com.donnydon.podmax.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PodcastEntity::class, EpisodeEntity::class, QueueEntity::class, FolderEntity::class, BookmarkEntity::class,
    ],
    version = 4,
    exportSchema = true,
    autoMigrations = [
        // 2: private feeds, feed errors, download limits (new columns only).
        AutoMigration(from = 1, to = 2),
        // 3: podcasts recommended by a podcast.
        AutoMigration(from = 2, to = 3, spec = PodDatabase.RefetchFeeds::class),
        // 4: folders, bookmarks, adding new episodes to Up Next (new tables and columns only).
        AutoMigration(from = 3, to = 4),
    ],
)
abstract class PodDatabase : RoomDatabase() {
    abstract fun podcastDao(): PodcastDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun queueDao(): QueueDao
    abstract fun folderDao(): FolderDao
    abstract fun bookmarkDao(): BookmarkDao

    /**
     * Forgets the feeds' version tags, so the next refresh reads them in full. Otherwise a feed that
     * hasn't changed since would answer "not modified" and its newly supported parts stay unknown.
     */
    class RefetchFeeds : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL("UPDATE podcasts SET etag = NULL, lastModified = NULL")
        }
    }

    companion object {
        fun create(context: Context): PodDatabase =
            Room.databaseBuilder(context, PodDatabase::class.java, "podmax.db").build()
    }
}
