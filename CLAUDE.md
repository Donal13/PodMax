# PodMax — notes for working on this codebase

Private, Android-only podcast player (Kotlin, Jetpack Compose, Media3). The owner wants **no tracking, no ads, no AI features (no transcripts, summaries, or "smart" anything)**. Don't add analytics, crash reporting, Firebase, or any third-party SDK that phones home.

## Layout
- `data/` — Room (`db/`), DataStore settings, feed + OPML parsing (`feed/`), Apple directory search (`search/`), OkHttp client with https-upgrade and tracking-prefix stripping (`net/`), `PodcastRepository` (subscribe/refresh/queue).
- `playback/` — `PlaybackService` (MediaLibraryService: notification, lock screen, headset keys, Android Auto, resumption), `PodPlayer` (ForwardingPlayer for skip durations), `SleepTimer`, `PlayerConnection` (UI's MediaController), `NowPlaying` (in-process state for widgets/UI).
- `download/` — WorkManager `DownloadWorker` (Range-resume, cancel-safe DB updates).
- `work/` — `RefreshWorker` (periodic feed refresh) and notifications.
- `widget/` — Glance widgets (player: responsive sizes; Up Next list). Actions use a short-lived MediaController; `play()` on an empty player triggers `onPlaybackResumption`.
- `ui/` — Compose screens, `AppUi.kt` (scaffold + nav), `AppLocals.kt` (CompositionLocals + `EpisodeActions`).

## Design decisions
- The player holds **one episode at a time**; Up Next lives in the `queue` table and `PlaybackService.onEpisodeFinished` loads the next one. Don't mirror the queue into the player playlist.
- Previous/next player commands are removed for all controllers so system UI shows the skip back/forward buttons (`SLOT_BACK/SLOT_FORWARD` media button preferences); headset next/previous are mapped in `onMediaButtonEvent`.
- Speed changes from any source are persisted in `onPlaybackParametersChanged` (per-podcast if the podcast has its own speed, else the default).
- Widget `SizeMode.Responsive` buckets: the launcher picks the bucket *closest* (not largest) to the real size, so each layout has narrow and wide buckets.

## Toolchain pins
AGP 8.13.2 / Kotlin 2.3.21 / KSP 2.3.10 / Compose BOM 2026.06.01 / Media3 1.10.1 / OkHttp 4.12 (what Coil 3.5 uses). Newer AndroidX lines (lifecycle 2.11+) need AGP 9 + compileSdk 37 — upgrade deliberately.

## Build & test
- `./gradlew :app:testDebugUnitTest` — parser/OPML/tracking tests (kxml2 provides XmlPullParser on the JVM).
- Release signing: `keystore.properties` + `podmax-release.jks` (gitignored; owner must keep backups).
- Room is at schema version 1 with exported schemas in `app/schemas/`; any entity change needs a version bump **and a migration** (users' libraries must survive updates).
- Emulator: AVD `podmax_api36`. The headless emulator binary segfaults on this machine; run `emulator -avd podmax_api36 -qt-hide-window -no-audio -no-snapshot-save` instead.
