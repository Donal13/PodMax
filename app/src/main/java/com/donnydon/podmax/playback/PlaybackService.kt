package com.donnydon.podmax.playback

import android.content.Intent
import android.media.audiofx.LoudnessEnhancer
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.donnydon.podmax.PodMaxApp
import com.donnydon.podmax.R
import com.donnydon.podmax.data.Chapters
import com.donnydon.podmax.data.db.PodcastEntity
import com.donnydon.podmax.data.net.Http
import com.donnydon.podmax.data.net.HttpStatusException
import com.donnydon.podmax.data.settings.AppSettings
import com.donnydon.podmax.widget.WidgetUpdater
import com.donnydon.podmax.work.Notifications
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Plays episodes in the background. Its media session drives the notification, the lock screen
 * and system media controls, Bluetooth/headset buttons, widgets and Android Auto.
 *
 * The player holds one episode at a time; "Up Next" lives in the database and the next episode is
 * loaded here when the current one finishes.
 */
@UnstableApi
class PlaybackService : MediaLibraryService() {

    private val container get() = (application as PodMaxApp).container
    private val scope = MainScope()

    private lateinit var exo: ExoPlayer
    private lateinit var player: PodPlayer
    private var session: MediaLibrarySession? = null
    private var loudness: LoudnessEnhancer? = null
    private var appliedSettings: AppSettings? = null

    private var currentEpisodeId = -1L
    private var currentPodcast: PodcastEntity? = null
    private var tickerJob: Job? = null
    private var finishing = false
    /** The renewed link that was last tried, so one that fails as well isn't tried forever. */
    private var retriedUrl: String? = null
    /** When playing last stopped, or 0 for an episode that hasn't played since it was loaded. */
    private var pausedAt = 0L
    private var pendingListenedMs = 0L
    private var pendingSavedMs = 0L

    override fun onCreate() {
        super.onCreate()
        val settings = container.settings.settings.value

        // Streams use the app's HTTP client: same user agent, same https upgrade.
        val http = OkHttpDataSource.Factory(Http.client).setUserAgent(Http.USER_AGENT)
        val extractors = DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
        exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http), extractors)
                    .setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy() {
                        // A refused link stays refused; onPlayerError looks for a new one instead.
                        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
                            if (isDeadLink(info.exception)) C.TIME_UNSET else super.getRetryDelayMsFor(info)
                    })
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo.skipSilenceEnabled = settings.skipSilence

        player = PodPlayer(
            exo,
            skipBackMs = { container.settings.settings.value.skipBackSec * 1000L },
            skipForwardMs = { container.settings.settings.value.skipForwardSec * 1000L },
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(Notifications.openAppIntent(this, Notifications.DEST_PLAYER))
            .setMediaButtonPreferences(mediaButtons(settings, 1f))
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_stat_podmax)
            }
        )
        exo.addListener(listener)
        container.sleepTimer.attach(player)
        container.nowPlaying.state.value = container.nowPlaying.state.value.copy(serviceAlive = true)

        scope.launch {
            container.settings.settings.collect { applySettings(it) }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onDestroy() {
        // When paused it's saved already, and saving again would count as listening now.
        if (exo.playWhenReady) savePosition()
        flushStats()
        container.sleepTimer.detach()
        container.nowPlaying.state.value = container.nowPlaying.state.value.copy(
            isPlaying = false,
            serviceAlive = false,
            positionMs = if (::exo.isInitialized) exo.currentPosition else 0,
        )
        WidgetUpdater.updatePlayer(this)
        loudness?.release()
        loudness = null
        session?.release()
        session = null
        exo.removeListener(listener)
        exo.release()
        scope.cancel()
        super.onDestroy()
    }

    // ---- Settings & buttons ------------------------------------------------------------------

    private fun applySettings(s: AppSettings) {
        val old = appliedSettings
        appliedSettings = s
        if (old == null || old.skipSilence != s.skipSilence) exo.skipSilenceEnabled = s.skipSilence
        if (old == null || old.volumeBoost != s.volumeBoost) updateLoudness()
        if (old == null || old.skipBackSec != s.skipBackSec || old.skipForwardSec != s.skipForwardSec) {
            session?.setMediaButtonPreferences(mediaButtons(s, exo.playbackParameters.speed))
        }
    }

    private fun mediaButtons(s: AppSettings, speed: Float): List<CommandButton> = listOf(
        CommandButton.Builder(backIcon(s.skipBackSec))
            .setPlayerCommand(Player.COMMAND_SEEK_BACK)
            .setDisplayName(getString(R.string.skip_back_seconds, s.skipBackSec))
            .setSlots(CommandButton.SLOT_BACK)
            .build(),
        CommandButton.Builder(forwardIcon(s.skipForwardSec))
            .setPlayerCommand(Player.COMMAND_SEEK_FORWARD)
            .setDisplayName(getString(R.string.skip_forward_seconds, s.skipForwardSec))
            .setSlots(CommandButton.SLOT_FORWARD)
            .build(),
        CommandButton.Builder(speedIcon(speed))
            .setSessionCommand(SPEED_COMMAND)
            .setDisplayName(getString(R.string.playback_speed))
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build(),
    )

    private fun backIcon(sec: Int) = when (sec) {
        5 -> CommandButton.ICON_SKIP_BACK_5
        10 -> CommandButton.ICON_SKIP_BACK_10
        15 -> CommandButton.ICON_SKIP_BACK_15
        30 -> CommandButton.ICON_SKIP_BACK_30
        else -> CommandButton.ICON_SKIP_BACK
    }

    private fun forwardIcon(sec: Int) = when (sec) {
        5 -> CommandButton.ICON_SKIP_FORWARD_5
        10 -> CommandButton.ICON_SKIP_FORWARD_10
        15 -> CommandButton.ICON_SKIP_FORWARD_15
        30 -> CommandButton.ICON_SKIP_FORWARD_30
        else -> CommandButton.ICON_SKIP_FORWARD
    }

    private fun speedIcon(speed: Float) = when {
        abs(speed - 0.5f) < 0.01f -> CommandButton.ICON_PLAYBACK_SPEED_0_5
        abs(speed - 0.8f) < 0.01f -> CommandButton.ICON_PLAYBACK_SPEED_0_8
        abs(speed - 1.0f) < 0.01f -> CommandButton.ICON_PLAYBACK_SPEED_1_0
        abs(speed - 1.2f) < 0.01f -> CommandButton.ICON_PLAYBACK_SPEED_1_2
        abs(speed - 1.5f) < 0.01f -> CommandButton.ICON_PLAYBACK_SPEED_1_5
        abs(speed - 1.8f) < 0.01f -> CommandButton.ICON_PLAYBACK_SPEED_1_8
        abs(speed - 2.0f) < 0.01f -> CommandButton.ICON_PLAYBACK_SPEED_2_0
        else -> CommandButton.ICON_PLAYBACK_SPEED
    }

    private fun cycleSpeed() {
        val current = exo.playbackParameters.speed
        val next = SPEED_CYCLE.firstOrNull { it > current + 0.01f } ?: SPEED_CYCLE.first()
        player.setPlaybackSpeed(next)
    }

    private fun updateLoudness() {
        loudness?.release()
        loudness = null
        val enabled = container.settings.settings.value.volumeBoost
        val sessionId = exo.audioSessionId
        if (enabled && sessionId != C.AUDIO_SESSION_ID_UNSET) {
            loudness = runCatching {
                LoudnessEnhancer(sessionId).apply {
                    setTargetGain(BOOST_MILLIBELS)
                    this.enabled = true
                }
            }.getOrNull()
        }
    }

    // ---- Episode lifecycle -------------------------------------------------------------------

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            onEpisodeChanged(MediaIds.episodeId(mediaItem?.mediaId) ?: -1)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) rewindAfterPause() else pausedAt = SystemClock.elapsedRealtime()
            savePosition()
            if (isPlaying) startTicker() else {
                stopTicker()
                flushStats()
            }
            publish()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = publish()

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) onEpisodeFinished()
            if (playbackState == Player.STATE_READY) {
                val id = currentEpisodeId
                val d = exo.duration
                if (id > 0 && d > 0) container.scope.launch { container.db.episodeDao().saveDuration(id, d) }
            }
            publish()
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (container.nowPlaying.state.value.chapters.isNotEmpty()) return
            val chapters = Chapters.fromTracks(tracks)
            if (chapters.isNotEmpty()) {
                container.nowPlaying.state.value = container.nowPlaying.state.value.copy(chapters = chapters)
            }
        }

        override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
            val speed = playbackParameters.speed
            session?.setMediaButtonPreferences(mediaButtons(container.settings.settings.value, speed))
            // Remember the speed wherever it was changed (app, notification, lock screen, car).
            val podcast = currentPodcast
            container.scope.launch {
                if (podcast?.playbackSpeed != null) {
                    if (podcast.playbackSpeed != speed) {
                        container.db.podcastDao().get(podcast.id)?.let {
                            container.repository.updatePodcast(it.copy(playbackSpeed = speed))
                        }
                        currentPodcast = podcast.copy(playbackSpeed = speed)
                    }
                } else if (container.settings.settings.value.defaultSpeed != speed) {
                    container.settings.setDefaultSpeed(speed)
                }
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                // A place chosen while paused is where the listener wants to start.
                if (!exo.isPlaying) pausedAt = SystemClock.elapsedRealtime()
                savePosition()
                publish()
            }
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) = updateLoudness()

        override fun onPlayerError(error: PlaybackException) {
            val uri = exo.currentMediaItem?.localConfiguration?.uri ?: return
            val id = currentEpisodeId
            if (id <= 0) return
            val position = exo.currentPosition
            if (uri.scheme == "file") {
                // A deleted or broken download: fall back to streaming from where we were.
                scope.launch {
                    container.downloads.delete(id)
                    stream(id, position)
                }
            } else if (isDeadLink(error)) {
                // Private feeds hand out links that expire: get the current one and carry on.
                scope.launch {
                    val item = container.db.episodeDao().item(id) ?: return@launch
                    val known = item.episode.audioUrl
                    val loadedKnown = item.toMediaItem(null, skipTracking()).localConfiguration?.uri == uri
                    // A refresh since this episode was loaded may already have brought a newer link.
                    val fresh = (if (loadedKnown) container.repository.freshAudioUrl(id, known) else known)
                    if (fresh == null || fresh == retriedUrl) return@launch
                    retriedUrl = fresh
                    if (currentEpisodeId == id && exo.playerError != null) stream(id, position)
                }
            }
        }
    }

    /** Loads an episode from the network, whatever is on the phone, and plays it if it was playing. */
    private suspend fun stream(id: Long, positionMs: Long) {
        val item = container.db.episodeDao().item(id) ?: return
        exo.setMediaItem(item.toMediaItem(null, skipTracking()), positionMs)
        exo.prepare()
    }

    private fun isDeadLink(error: Throwable): Boolean =
        generateSequence(error) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
            .any { HttpStatusException.isDeadLink(it.responseCode) }

    private fun onEpisodeChanged(id: Long) {
        if (id == currentEpisodeId) return
        currentEpisodeId = id
        currentPodcast = null
        pausedAt = 0
        container.nowPlaying.state.value = container.nowPlaying.state.value.copy(
            episodeId = id,
            chapters = emptyList(),
        )
        publish()
        if (id <= 0) return
        scope.launch {
            val dao = container.db.episodeDao()
            container.settings.setLastEpisodeId(id)
            val item = dao.item(id) ?: return@launch
            if (item.episode.played) dao.setPlayed(listOf(id), false)
            dao.clearNew(id)
            dao.savePosition(id, exo.currentPosition, System.currentTimeMillis())
            if (item.inQueue) container.repository.removeFromQueue(id)
            val podcast = container.db.podcastDao().get(item.episode.podcastId)
            currentPodcast = podcast
            val speed = podcast?.playbackSpeed ?: container.settings.current().defaultSpeed
            if (currentEpisodeId == id) player.setPlaybackSpeed(speed)
            WidgetUpdater.updatePlayer(this@PlaybackService)
            item.episode.chaptersUrl?.let { url ->
                val chapters = Chapters.fetchJson(url)
                if (chapters.isNotEmpty() && currentEpisodeId == id) {
                    container.nowPlaying.state.value = container.nowPlaying.state.value.copy(chapters = chapters)
                }
            }
        }
    }

    private fun onEpisodeFinished() {
        if (finishing) return
        finishing = true
        val id = currentEpisodeId
        scope.launch {
            try {
                if (id > 0) container.repository.setPlayed(listOf(id), true)
                val stopHere = container.sleepTimer.onEpisodeEnded()
                val settings = container.settings.current()
                val nextId = if (!stopHere && settings.continuousPlayback) container.db.queueDao().first() else null
                val next = nextId?.let { container.db.episodeDao().item(it) }
                if (next != null) {
                    val start = startPositionFor(next.episode.id)
                    exo.setMediaItem(next.toMediaItem(container.downloads.localFile(next.episode.downloadPath), skipTracking()), start)
                    exo.prepare()
                    exo.play()
                } else {
                    exo.stop()
                    exo.clearMediaItems()
                    container.settings.setLastEpisodeId(-1)
                }
            } finally {
                finishing = false
                WidgetUpdater.updatePlayer(this@PlaybackService)
            }
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var lastPosition = exo.currentPosition
            var ticks = 0
            while (isActive) {
                delay(1000)
                ticks++
                val position = exo.currentPosition
                val advanced = position - lastPosition
                lastPosition = position
                if (exo.isPlaying) {
                    pendingListenedMs += 1000
                    if (advanced in 1..10_000) pendingSavedMs += (advanced - 1000).coerceAtLeast(0)
                }
                if (ticks % 5 == 0) savePosition()
                if (ticks % 30 == 0) {
                    flushStats()
                    publish()
                }
                // Skip the outro, if the listener set one for this podcast.
                val outroMs = (currentPodcast?.skipOutroSec ?: 0) * 1000L
                val duration = exo.duration
                if (outroMs > 0 && duration > 0 && position >= duration - outroMs && !finishing) {
                    onEpisodeFinished()
                }
            }
        }
    }

    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    /** Goes back a little if the listener was away for a while (or on a long call). */
    private fun rewindAfterPause() {
        val since = pausedAt
        pausedAt = 0
        if (since == 0L || SystemClock.elapsedRealtime() - since < Resume.LONG_PAUSE_MS) return
        val position = exo.currentPosition
        val target = Resume.rewind(position, rewindMs(), (currentPodcast?.skipIntroSec ?: 0) * 1000L)
        if (target < position) exo.seekTo(target)
    }

    private fun rewindMs() = container.settings.settings.value.rewindSec * 1000L

    private fun savePosition() {
        if (!::exo.isInitialized) return
        val id = currentEpisodeId
        if (id <= 0 || exo.playbackState == Player.STATE_ENDED || finishing) return
        val position = exo.currentPosition
        if (position <= 0 && exo.playbackState == Player.STATE_IDLE) return
        container.scope.launch {
            container.db.episodeDao().savePosition(id, position, System.currentTimeMillis())
        }
    }

    private fun flushStats() {
        val listened = pendingListenedMs
        val saved = pendingSavedMs
        if (listened == 0L && saved == 0L) return
        pendingListenedMs = 0
        pendingSavedMs = 0
        container.scope.launch { container.settings.addListeningStats(listened, saved) }
    }

    private fun publish() {
        val playing = exo.playWhenReady &&
            exo.playbackState != Player.STATE_ENDED &&
            exo.playbackState != Player.STATE_IDLE
        val before = container.nowPlaying.state.value
        val after = before.copy(
            episodeId = currentEpisodeId,
            isPlaying = playing,
            positionMs = exo.currentPosition,
            durationMs = exo.duration.takeIf { it > 0 } ?: 0,
            serviceAlive = true,
        )
        container.nowPlaying.state.value = after
        if (before.isPlaying != after.isPlaying || before.episodeId != after.episodeId ||
            abs(before.positionMs - after.positionMs) > 20_000
        ) {
            WidgetUpdater.updatePlayer(this)
        }
    }

    /** Where to start an episode: around its saved position, or after the intro if it's fresh. */
    private suspend fun startPositionFor(episodeId: Long): Long {
        val e = container.db.episodeDao().get(episodeId) ?: return 0
        return Resume.start(
            savedMs = if (e.played) 0 else e.positionMs,
            durationMs = e.durationMs,
            pausedForMs = System.currentTimeMillis() - e.lastPlayedAt,
            rewindMs = rewindMs(),
            introMs = (container.db.podcastDao().get(e.podcastId)?.skipIntroSec ?: 0) * 1000L,
        )
    }

    private suspend fun resolve(episodeId: Long): MediaItem? {
        val item = container.db.episodeDao().item(episodeId) ?: return null
        return item.toMediaItem(container.downloads.localFile(item.episode.downloadPath), skipTracking())
    }

    private fun skipTracking() = container.settings.settings.value.skipTrackingRedirects

    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        scope.launch {
            try {
                result.set(block())
            } catch (e: CancellationException) {
                result.cancel(false)
            } catch (e: Throwable) {
                result.setException(e)
            }
        }
        return result
    }

    // ---- Session callback --------------------------------------------------------------------

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val playerCommands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                .removeAll(
                    Player.COMMAND_SEEK_TO_NEXT,
                    Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                    Player.COMMAND_SEEK_TO_PREVIOUS,
                    Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
                )
                .build()
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SPEED_COMMAND)
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailablePlayerCommands(playerCommands)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == SPEED_COMMAND.customAction) {
                cycleSpeed()
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean {
            val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
                ?: return false
            val forward = key.keyCode == KeyEvent.KEYCODE_MEDIA_NEXT ||
                key.keyCode == KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD ||
                key.keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
            val back = key.keyCode == KeyEvent.KEYCODE_MEDIA_PREVIOUS ||
                key.keyCode == KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD ||
                key.keyCode == KeyEvent.KEYCODE_MEDIA_REWIND
            if (!forward && !back) return false
            if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) {
                if (forward) player.seekForward() else player.seekBack()
            }
            return true
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = future {
            mediaItems.mapNotNull { item ->
                val id = MediaIds.episodeId(item.mediaId)
                if (id == null) item.takeIf { it.localConfiguration != null } else resolve(id)
            }
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            if (exo.playWhenReady) savePosition()
            return future {
                val index = if (startIndex == C.INDEX_UNSET) 0 else startIndex.coerceIn(0, mediaItems.lastIndex)
                val requested = mediaItems[index]
                val id = MediaIds.episodeId(requested.mediaId)
                    ?: throw IllegalArgumentException("Unknown item ${requested.mediaId}")
                val resolved = resolve(id) ?: throw IllegalArgumentException("Episode $id not found")
                val start = if (startPositionMs != C.TIME_UNSET && startPositionMs > 0) startPositionMs else startPositionFor(id)
                MediaSession.MediaItemsWithStartPosition(listOf(resolved), 0, start)
            }
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
            val last = container.settings.current().lastEpisodeId
            val id = last.takeIf { it > 0 && container.db.episodeDao().get(it) != null }
                ?: container.db.queueDao().first()
                ?: throw IllegalStateException("Nothing to resume")
            val item = resolve(id) ?: throw IllegalStateException("Nothing to resume")
            MediaSession.MediaItemsWithStartPosition(listOf(item), 0, startPositionFor(id))
        }

        // Android Auto / external browsers.

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(
            LibraryResult.ofItem(browsableItem(MediaIds.ROOT, getString(R.string.app_name)), params)
        )

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = future {
            val episodeId = MediaIds.episodeId(mediaId)
            val item = when {
                episodeId != null -> resolve(episodeId)
                else -> rootChildren().firstOrNull { it.mediaId == mediaId }
            }
            if (item != null) LibraryResult.ofItem(item, null)
            else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val dao = container.db.episodeDao()
            val all: List<MediaItem> = when (parentId) {
                MediaIds.ROOT -> rootChildren()
                MediaIds.QUEUE -> dao.queue().map { it.toMediaItem(null) }
                MediaIds.LATEST -> dao.latest(100).map { it.toMediaItem(null) }
                MediaIds.DOWNLOADS -> dao.downloaded().map { it.toMediaItem(null) }
                MediaIds.PODCASTS -> container.db.podcastDao().subscriptions().map { it.toBrowsableItem() }
                else -> {
                    val podcastId = MediaIds.podcastId(parentId)
                    if (podcastId != null) dao.forPodcast(podcastId, 200).map { it.toMediaItem(null) }
                    else emptyList()
                }
            }
            val from = (page * pageSize).coerceAtMost(all.size)
            val to = (from + pageSize).coerceAtMost(all.size)
            LibraryResult.ofItemList(all.subList(from, to), params)
        }

        private fun rootChildren() = listOf(
            browsableItem(MediaIds.QUEUE, getString(R.string.tab_queue)),
            browsableItem(MediaIds.LATEST, getString(R.string.tab_latest)),
            browsableItem(MediaIds.DOWNLOADS, getString(R.string.tab_downloads)),
            browsableItem(MediaIds.PODCASTS, getString(R.string.tab_library)),
        )
    }

    companion object {
        val SPEED_COMMAND = SessionCommand("podmax.CYCLE_SPEED", Bundle.EMPTY)
        private val SPEED_CYCLE = listOf(0.8f, 1.0f, 1.2f, 1.5f, 1.8f, 2.0f)
        private const val BOOST_MILLIBELS = 800
    }
}
