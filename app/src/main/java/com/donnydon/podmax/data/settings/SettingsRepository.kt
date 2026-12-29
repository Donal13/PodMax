package com.donnydon.podmax.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

enum class LibrarySort { RECENTLY_UPDATED, TITLE, DATE_ADDED }

enum class DownloadSort { BY_PODCAST, NEWEST, OLDEST, LARGEST, RECENTLY_DOWNLOADED }

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val skipBackSec: Int = 10,
    val skipForwardSec: Int = 30,
    val defaultSpeed: Float = 1f,
    val skipSilence: Boolean = false,
    val volumeBoost: Boolean = false,
    val continuousPlayback: Boolean = true,
    val autoDeletePlayed: Boolean = false,
    val wifiOnlyDownloads: Boolean = true,
    /** Automatic downloads to keep per podcast, unless it has its own limit. 0 keeps all. */
    val keepDownloads: Int = 0,
    /** Space downloads may use, in GB. 0 means no limit. */
    val storageCapGb: Int = 0,
    val downloadSort: DownloadSort = DownloadSort.BY_PODCAST,
    /** Country for charts and search, as a two-letter code. Null follows the phone's region. */
    val directoryCountry: String? = null,
    /** Seconds to go back when resuming after a long pause. 0 turns it off. */
    val rewindSec: Int = 10,
    /** Show the bookmark button in the player. */
    val bookmarkButton: Boolean = true,
    val refreshIntervalHours: Int = 6,
    val notifyNewEpisodes: Boolean = true,
    val librarySort: LibrarySort = LibrarySort.RECENTLY_UPDATED,
    val lastEpisodeId: Long = -1,
    val sleepMinutes: Int = 30,
    val listenedMs: Long = 0,
    val savedMs: Long = 0,
    val askedNotificationPermission: Boolean = false,
    val skipTrackingRedirects: Boolean = true,
    val loaded: Boolean = false,
) {
    val storageCapBytes: Long get() = storageCapGb * (1L shl 30)
}

class SettingsRepository(private val context: Context, scope: CoroutineScope) {
    private object Keys {
        val theme = stringPreferencesKey("theme")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val skipBack = intPreferencesKey("skip_back")
        val skipForward = intPreferencesKey("skip_forward")
        val speed = floatPreferencesKey("default_speed")
        val skipSilence = booleanPreferencesKey("skip_silence")
        val boost = booleanPreferencesKey("volume_boost")
        val continuous = booleanPreferencesKey("continuous")
        val autoDelete = booleanPreferencesKey("auto_delete")
        val wifiOnly = booleanPreferencesKey("wifi_only")
        val keepDownloads = intPreferencesKey("keep_downloads")
        val storageCap = intPreferencesKey("storage_cap_gb")
        val downloadSort = stringPreferencesKey("download_sort")
        val directoryCountry = stringPreferencesKey("directory_country")
        val rewind = intPreferencesKey("rewind_sec")
        val bookmarkButton = booleanPreferencesKey("bookmark_button")
        val refreshHours = intPreferencesKey("refresh_hours")
        val notifyNew = booleanPreferencesKey("notify_new")
        val librarySort = stringPreferencesKey("library_sort")
        val lastEpisode = longPreferencesKey("last_episode")
        val sleepMinutes = intPreferencesKey("sleep_minutes")
        val listened = longPreferencesKey("stat_listened")
        val saved = longPreferencesKey("stat_saved")
        val askedNotif = booleanPreferencesKey("asked_notif")
        val skipTracking = booleanPreferencesKey("skip_tracking")

        // What goes into a backup, by type. Not the last episode (its id only means something on
        // this phone; Backups handles it) and not whether this phone asked for permission.
        val switches = listOf(dynamic, skipSilence, boost, continuous, autoDelete, wifiOnly, notifyNew, skipTracking, bookmarkButton)
        val numbers = listOf(skipBack, skipForward, keepDownloads, storageCap, refreshHours, sleepMinutes, rewind)
        val choices = listOf(theme, downloadSort, librarySort, directoryCountry)
        val stats = listOf(listened, saved)
    }

    val settings: StateFlow<AppSettings> = context.dataStore.data
        .map { p ->
            AppSettings(
                themeMode = p[Keys.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
                dynamicColor = p[Keys.dynamic] ?: true,
                skipBackSec = p[Keys.skipBack] ?: 10,
                skipForwardSec = p[Keys.skipForward] ?: 30,
                defaultSpeed = p[Keys.speed] ?: 1f,
                skipSilence = p[Keys.skipSilence] ?: false,
                volumeBoost = p[Keys.boost] ?: false,
                continuousPlayback = p[Keys.continuous] ?: true,
                autoDeletePlayed = p[Keys.autoDelete] ?: false,
                wifiOnlyDownloads = p[Keys.wifiOnly] ?: true,
                keepDownloads = p[Keys.keepDownloads] ?: 0,
                storageCapGb = p[Keys.storageCap] ?: 0,
                downloadSort = p[Keys.downloadSort]?.let { runCatching { DownloadSort.valueOf(it) }.getOrNull() }
                    ?: DownloadSort.BY_PODCAST,
                directoryCountry = p[Keys.directoryCountry],
                rewindSec = p[Keys.rewind] ?: 10,
                bookmarkButton = p[Keys.bookmarkButton] ?: true,
                refreshIntervalHours = p[Keys.refreshHours] ?: 6,
                notifyNewEpisodes = p[Keys.notifyNew] ?: true,
                librarySort = p[Keys.librarySort]?.let { runCatching { LibrarySort.valueOf(it) }.getOrNull() }
                    ?: LibrarySort.RECENTLY_UPDATED,
                lastEpisodeId = p[Keys.lastEpisode] ?: -1,
                sleepMinutes = p[Keys.sleepMinutes] ?: 30,
                listenedMs = p[Keys.listened] ?: 0,
                savedMs = p[Keys.saved] ?: 0,
                askedNotificationPermission = p[Keys.askedNotif] ?: false,
                skipTrackingRedirects = p[Keys.skipTracking] ?: true,
                loaded = true,
            )
        }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    /** Settings once they have been read from disk (never the placeholder defaults). */
    suspend fun current(): AppSettings = settings.first { it.loaded }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }

    /** The listener's settings and stats by name, for a backup. Settings never changed are left out. */
    suspend fun export(): Map<String, Any> {
        val names = (Keys.switches + Keys.numbers + Keys.choices + Keys.stats + Keys.speed).mapTo(HashSet()) { it.name }
        return context.dataStore.data.first().asMap().mapKeys { it.key.name }.filterKeys { it in names }
    }

    /** Takes over stats from a backup and, if [withSettings], the settings as well. */
    suspend fun restore(values: Map<String, Any>, withSettings: Boolean) = edit { p ->
        // The larger one: restoring twice, or on the same phone, must not count anything double.
        Keys.stats.forEach { key -> (values[key.name] as? Number)?.let { p[key] = maxOf(it.toLong(), p[key] ?: 0) } }
        if (!withSettings) return@edit
        fun <T : Any> put(key: Preferences.Key<T>, value: T?) {
            if (value == null) p.remove(key) else p[key] = value
        }
        Keys.switches.forEach { put(it, values[it.name] as? Boolean) }
        Keys.numbers.forEach { put(it, (values[it.name] as? Number)?.toInt()?.coerceAtLeast(0)) }
        Keys.choices.forEach { put(it, values[it.name] as? String) }
        put(Keys.speed, (values[Keys.speed.name] as? Number)?.toFloat()?.coerceIn(0.5f, 3f))
    }

    suspend fun setThemeMode(v: ThemeMode) = edit { it[Keys.theme] = v.name }
    suspend fun setDynamicColor(v: Boolean) = edit { it[Keys.dynamic] = v }
    suspend fun setSkipBack(v: Int) = edit { it[Keys.skipBack] = v }
    suspend fun setSkipForward(v: Int) = edit { it[Keys.skipForward] = v }
    suspend fun setDefaultSpeed(v: Float) = edit { it[Keys.speed] = v }
    suspend fun setSkipSilence(v: Boolean) = edit { it[Keys.skipSilence] = v }
    suspend fun setVolumeBoost(v: Boolean) = edit { it[Keys.boost] = v }
    suspend fun setContinuousPlayback(v: Boolean) = edit { it[Keys.continuous] = v }
    suspend fun setAutoDeletePlayed(v: Boolean) = edit { it[Keys.autoDelete] = v }
    suspend fun setWifiOnly(v: Boolean) = edit { it[Keys.wifiOnly] = v }
    suspend fun setKeepDownloads(v: Int) = edit { it[Keys.keepDownloads] = v }
    suspend fun setStorageCapGb(v: Int) = edit { it[Keys.storageCap] = v }
    suspend fun setDirectoryCountry(v: String?) = edit {
        if (v == null) it.remove(Keys.directoryCountry) else it[Keys.directoryCountry] = v
    }
    suspend fun setRewindSec(v: Int) = edit { it[Keys.rewind] = v }
    suspend fun setBookmarkButton(v: Boolean) = edit { it[Keys.bookmarkButton] = v }
    suspend fun setDownloadSort(v: DownloadSort) = edit { it[Keys.downloadSort] = v.name }
    suspend fun setRefreshIntervalHours(v: Int) = edit { it[Keys.refreshHours] = v }
    suspend fun setNotifyNewEpisodes(v: Boolean) = edit { it[Keys.notifyNew] = v }
    suspend fun setLibrarySort(v: LibrarySort) = edit { it[Keys.librarySort] = v.name }
    suspend fun setLastEpisodeId(v: Long) = edit { it[Keys.lastEpisode] = v }
    suspend fun setSleepMinutes(v: Int) = edit { it[Keys.sleepMinutes] = v }
    suspend fun setSkipTrackingRedirects(v: Boolean) = edit { it[Keys.skipTracking] = v }
    suspend fun setAskedNotificationPermission() = edit { it[Keys.askedNotif] = true }
    suspend fun addListeningStats(listenedMs: Long, savedMs: Long) = edit {
        it[Keys.listened] = (it[Keys.listened] ?: 0) + listenedMs
        it[Keys.saved] = (it[Keys.saved] ?: 0) + savedMs
    }
    suspend fun resetStats() = edit {
        it[Keys.listened] = 0
        it[Keys.saved] = 0
    }
}
