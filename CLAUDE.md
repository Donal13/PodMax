# PodMax — notes for working on this codebase

Private, Android-only podcast player (Kotlin, Jetpack Compose, Media3). The owner wants **no tracking, no ads, no AI features (no transcripts, summaries, or "smart" anything)**. Don't add analytics, crash reporting, Firebase, or any third-party SDK that phones home.

## Layout
- `data/` — Room (`db/`), DataStore settings, feed + OPML parsing (`feed/`), Apple directory search and charts, feed finding from websites (`search/`), OkHttp client with https-upgrade and tracking-prefix stripping (`net/`), backup and restore (`backup/`), `PodcastRepository` (subscribe/refresh/queue).
- `playback/` — `PlaybackService` (MediaLibraryService: notification, lock screen, headset keys, Android Auto, resumption), `PodPlayer` (ForwardingPlayer for skip durations), `SleepTimer`, `PlayerConnection` (UI's MediaController), `Resume` (where playback picks up, with the rewind after a long pause), `NowPlaying` (in-process state for widgets/UI).
- `download/` — WorkManager `DownloadWorker` (Range-resume, cancel-safe DB updates), `DownloadLimits` (which automatic downloads to remove).
- `work/` — `RefreshWorker` (periodic feed refresh) and notifications.
- `widget/` — Glance widgets (player: `PlayerWidgetPlan` decides what goes where at a size, `WidgetCover` draws the background; Up Next list). Actions use a short-lived MediaController; `play()` on an empty player triggers `onPlaybackResumption`.
- `ui/` — Compose screens, `AppUi.kt` (scaffold + nav), `AppLocals.kt` (CompositionLocals + `EpisodeActions`).

## Design decisions
- The player holds **one episode at a time**; Up Next lives in the `queue` table and `PlaybackService.onEpisodeFinished` loads the next one. Don't mirror the queue into the player playlist.
- Change the queue only through `QueueDao.edit` (one transaction): several feeds refresh at once and may all add to it. Entries a podcast added by itself have `automatic = 1` and don't protect a download from `DownloadLimits`; otherwise "keep the latest 3" would never remove anything.
- Folders are just rows of name + podcast, so an empty folder doesn't exist. Folder names are unique regardless of case; `FolderScreen`, `PodcastFoldersDialog` and `Backups` each check this.
- `lastPlayedAt` tells how long an episode was paused, so don't save the position while nothing is playing: that would count as listening now and cancel the rewind.
- Extras not everyone will like can be turned off (automatic Up Next, bookmark button, rewind) or stay out of sight until used (folders).
- Previous/next player commands are removed for all controllers so system UI shows the skip back/forward buttons (`SLOT_BACK/SLOT_FORWARD` media button preferences); headset next/previous are mapped in `onMediaButtonEvent`.
- Speed changes from any source are persisted in `onPlaybackParametersChanged` (per-podcast if the podcast has its own speed, else the default).
- Private feeds (`PrivateFeeds`, `PodcastEntity.isPrivate`): the feed address is a secret. Never put it, or an audio URL from it, in anything shared, shown in full or logged; use `PrivateFeeds.shareableLink` / `display`.
- Private hosts sign audio links that expire. On 401/403/404/410 the download worker and `PlaybackService` ask `PodcastRepository.freshAudioUrl`, which refetches the feed *without* an etag (at most once a minute per feed).
- Feed logins go through `FeedLoginInterceptor`, a network interceptor, so each redirect hop is checked: https and the feed's own host only.
- Automatic clean-up (`DownloadLimits`) only touches episodes with `autoDownloaded = 1` that aren't starred, started, playing or queued by the listener, and runs after a download finishes, never before.
- Discovery stays free of algorithms: charts and search come from Apple, recommendations only from the podcast's own `podcast:podroll`. Podrolls rarely include names, so `RecommendedViewModel` reads each recommended feed (`PodcastRepository.peek`), and only when the listener opens the list.
- `PodcastRepository.open` takes any address (feed, Apple Podcasts link, website). A website feed below the page's own path wins; several candidates become a choice instead of a guess.
- Apple's `episodeGuid` is often Apple's own id, not the feed's guid. `EpisodeDao.find` falls back to the same title with the closest date.
- Backups (`BackupFile`) hold one JSON object per line. When adding a column the listener controls, or a setting, add it there (`json`/`podcast`/`episode`) and to the lists in `SettingsRepository.Keys`; readers skip what they don't know, so `FORMAT` only changes if old apps would misread the file. Restoring merges and never removes (`Merge.kt`).
- `lastRefreshAt = 0` marks a restored podcast whose feed hasn't been read yet: its first refresh only treats episodes newer than `latestEpisodeAt` as new, or the whole back catalogue would be announced and downloaded.
- Newly parsed feed fields need the etags cleared in the migration (`PodDatabase.RefetchFeeds`), or unchanged feeds answer 304 and never fill them in.
- Both widgets use `SizeMode.Exact`: with `Responsive` the launcher picks the bucket *closest* (not largest) to the real size. From two cells wide the player widget has skip back, play and skip forward (only play until the episode has been started).
- The player widget looks like AudiMax's (the owner's audiobook app): the sharp cover only behind the text, darkened with `WidgetCover.shade` (more for a bright cover), and the buttons on a panel in the cover's `mainColor` (the player screen uses it too), darkened until white is readable. The owner chose this over a cover behind everything.
- The widget's background is one picture per size, so the cover and panel always meet and it can have round corners before Android 12.
- The player widget loads its episode and cover before `provideContent`, or it would flash empty at every update.
- Widget taps are handled one at a time, so an action must return quickly: `WidgetCommands.run` releases its controller later, in the app's scope.

## Toolchain pins
AGP 8.13.2 / Kotlin 2.3.21 / KSP 2.3.10 / Compose BOM 2026.06.01 / Media3 1.10.1 / OkHttp 4.12 (what Coil 3.5 uses). Newer AndroidX lines (lifecycle 2.11+) need AGP 9 + compileSdk 37 — upgrade deliberately.

## Build & test
- `./gradlew :app:testDebugUnitTest` — parser/directory/OPML/tracking tests (kxml2 and org.json stand in for Android's classes on the JVM).
- Release signing: `keystore.properties` + `podmax-release.jks` (gitignored; owner must keep backups).
- Room is at schema version 4 with exported schemas in `app/schemas/`; any entity change needs a version bump **and a migration** (users' libraries must survive updates). Added columns can use an `AutoMigration` with `@ColumnInfo(defaultValue = …)`.
- Emulator: AVD `podmax_api36`. The headless emulator binary segfaults on this machine; run `emulator -avd podmax_api36 -qt-hide-window -no-audio -no-snapshot-save` instead.
