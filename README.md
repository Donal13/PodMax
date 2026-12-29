# PodMax

A private podcast player for Android. No accounts, ads, analytics, AI features or transcripts. You subscribe, it downloads, you listen.

## Features

**Finding podcasts**
- Search for podcasts or single episodes in Apple's public podcast directory (no account or key)
- Top charts, overall and in 20 categories such as History, True Crime or News, for the country you choose
- Podcasts recommended by the makers of a show you're looking at, when their feed lists any. PodMax itself doesn't suggest anything
- Add a podcast by its RSS link, its website or a link from Apple Podcasts, or by tapping `itpc://`, `pcast://`, `podcast://` or `feed://` links on a website
- Share a link to PodMax from your browser to open it as a podcast
- Preview a show before following it
- Paid and members-only podcasts: paste the private RSS link from Patreon, Supercast, Supporting Cast and similar. PodMax marks these as private and never shares the link, renews audio links that expire, and tells you when a link stops working. You can swap in a new link without losing your place
- Back up everything to one file you keep: podcasts, positions, stars, bookmarks, folders, history, Up Next, settings and stats (not the downloaded audio). Restoring it on a new phone picks up where you left off, and on a phone in use it only adds, never removes
- Import and export your subscriptions as OPML (to move from or to other apps), with or without your private links

**Library**
- Grid of the shows you follow, with new-episode badges, sorted by recently updated, name or date added
- Folders to group your shows, if you want them; a show can be in several
- New tab across all your shows, filtered by All, Unplayed, In progress, Downloaded or Starred
- Per-show episode list with filters, search within the show, and newest/oldest-first ordering
- Show notes with working links; timestamps like `12:34` jump straight to that moment
- Star episodes, mark played or unplayed, see listening history

**Listening**
- Background playback with notification, lock-screen and Bluetooth/headset controls
- Skip back/forward with your own durations (headset next/previous buttons skip too)
- Playback speed 0.5×–3×, either one default or a speed per podcast
- Skip silence and volume boost
- Sleep timer (5 min to 1.5 h, or end of episode) with a fade-out; it only counts while audio plays
- Chapters, from Podcasting 2.0 chapter files and from chapters embedded in MP3s
- Up Next queue with drag-to-reorder and swipe-to-remove; the next episode plays automatically
- Optionally add a show's new episodes to Up Next by themselves, at the end or at the top. Off unless you turn it on for that show, and one button in Settings turns it off for all of them
- Bookmark a moment with a note, then jump back to it from the player, the episode or the list of all bookmarks. The player's button can be hidden
- Per-podcast intro and outro skipping
- Remembers your position in every episode, and goes back 5 to 30 seconds when you resume after 5 minutes or more (10 by default, or off)
- Android Auto

**Downloads**
- Download episodes for offline listening, with progress, cancel and resume
- Optional automatic download of new episodes, per podcast
- Grouped by podcast with the space each one uses, or sorted by date or size; select several to remove at once
- Limits for automatic downloads: keep the latest 1, 3, 5 or 10 per podcast, and an overall storage limit. Episodes you downloaded, starred, started or added to Up Next yourself are never removed to make room
- Wi-Fi only option, and automatic removal of finished episodes (starred ones stay)

**Widgets**
- **Player widget**, resizable:
  - 1×1: artwork with play/pause
  - one row: episode, skip back, play/pause, skip forward
  - two rows: large artwork, progress bar and full controls
- **Up Next widget**: your queue with artwork; tap any episode to play it
- Both widgets can also be placed on the lock screen, on Android versions that support it
- On every phone, the lock screen shows full media controls: artwork, seek bar, skip back, play/pause, skip forward and speed

**Look**
- Material You colours from your wallpaper, or PodMax's own orange theme
- Light, dark or follow-system

## Privacy

- No accounts, analytics, crash reporting or advertising SDKs. Your library, history and stats stay on the phone and are excluded from cloud backups. A backup file is only made when you ask, and goes where you save it. It isn't encrypted, so keep it private if you include members-only podcasts.
- The app only connects to the feeds and audio hosts you choose, and to Apple's directory when you search, browse charts or open an Apple Podcasts link. Apple gets your search words, the category and the country, nothing about you. Opening a website link or a show's recommendations reads those pages and feeds.
- **Tracking redirects are skipped.** Many podcasts send every play and download through measurement services (Podtrac, Spotify, Chartable, Podscribe, OP3, Magellan and others) that record your IP address. PodMax removes those hops and fetches the audio file directly. If a podcast won't play, you can turn this off in Settings → Privacy.
- The rare feed that asks for a user name and password gets them only from you, only over HTTPS, and only on its own host. They're stored on the phone.
- Every connection is upgraded to HTTPS when the host supports it. Plain HTTP is used only for old hosts that can't do encryption.
- Podcast hosts still see your IP address when you stream or download, as with any website. Ads read by the hosts or inserted into the audio by the podcast's host are part of the audio file and can't be removed.

## Installing on your phone

The ready-to-install file is `dist/PodMax-1.0.0.apk`.

**With a USB cable:**
1. On the phone, enable Developer options and USB debugging.
2. Connect the phone and run `adb install dist/PodMax-1.0.0.apk`.

**Without a cable:**
1. Copy the APK to the phone.
2. Open it and allow "Install unknown apps" for the file manager you're using.

Updates install over the existing app as long as they're signed with the same key, which is `podmax-release.jks` plus `keystore.properties`. **Back both files up.** Without them, a new version can only be installed after uninstalling the old one, which erases your library (Settings → Back up saves it first).

For Android Auto: an app installed outside the Play Store only shows up after you enable "Unknown sources" in Android Auto's developer settings (tap the version number in Android Auto's settings 10 times to unlock them).

## Building

Requirements: JDK 17+ (21 used), Android SDK with platform 36.

```bash
./gradlew :app:assembleRelease      # signed, shrunk APK → app/build/outputs/apk/release/
./gradlew :app:assembleDebug        # debug build, installs alongside as "com.donnydon.podmax.debug"
./gradlew :app:testDebugUnitTest    # feed, directory, OPML, private feed, clean-up, backup and resume tests
```
