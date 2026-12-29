package com.donnydon.podmax

import android.app.Application
import com.donnydon.podmax.data.PodcastRepository
import com.donnydon.podmax.data.backup.Backups
import com.donnydon.podmax.data.db.PodDatabase
import com.donnydon.podmax.data.db.login
import com.donnydon.podmax.data.net.HostLogin
import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.search.PodcastDirectory
import com.donnydon.podmax.data.settings.SettingsRepository
import com.donnydon.podmax.download.Downloads
import com.donnydon.podmax.playback.NowPlaying
import com.donnydon.podmax.playback.PlayerConnection
import com.donnydon.podmax.playback.SleepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Hand-wired app-wide objects. One per process. */
class AppContainer(val app: Application) {
    /** Work that should outlive any screen or service. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mainScope = MainScope()

    val db: PodDatabase = PodDatabase.create(app)
    val settings = SettingsRepository(app, scope)
    val downloads = Downloads(app, db, settings)
    val directory = PodcastDirectory()
    val repository = PodcastRepository(app, db, settings, downloads, directory)
    val backups = Backups(app, db, settings, repository, downloads)
    val nowPlaying = NowPlaying()
    val sleepTimer = SleepTimer(mainScope)
    val player = PlayerConnection(app, mainScope)

    init {
        // Audio and artwork of password-protected feeds need the feed's login too.
        scope.launch {
            db.podcastDao().observeWithLogin().collect { podcasts ->
                Http.logins.known = podcasts.mapNotNull { p -> p.login?.let { HostLogin.forFeed(p.feedUrl, it) } }
            }
        }
    }
}
