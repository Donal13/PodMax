package com.donnydon.podmax.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [PodcastEntity::class, EpisodeEntity::class, QueueEntity::class],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // 2: private feeds, feed errors, download limits (new columns only).
        AutoMigration(from = 1, to = 2),
    ],
)
abstract class PodDatabase : RoomDatabase() {
    abstract fun podcastDao(): PodcastDao
    abstract fun episodeDao(): EpisodeDao
    abstract fun queueDao(): QueueDao

    companion object {
        fun create(context: Context): PodDatabase =
            Room.databaseBuilder(context, PodDatabase::class.java, "podmax.db").build()
    }
}
