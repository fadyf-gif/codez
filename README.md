# Yuta4K Downloads (companion app)

A separate Android app (`com.yuta4k.companion`) that adds subtitle search and offline downloads for a Yuta / Xtream-style IPTV account.
It does **not** modify, replace or depend on the original Yuta4K APK, so the original login, Live TV, VOD and playback keep working untouched.

> STATUS: source only. It was written without access to the Android SDK or Gradle repositories, so it has **not** been compiled, signed or run.
> Expect to fix a few compile errors on first build, then run the test checklist below on a real tablet with your account.

## Build
Requirements: Android Studio Hedgehog+ (or JDK 17 + Android SDK 34 + Gradle 8.2+).

1. Open the `Yuta4KCompanion` folder in Android Studio and let it sync (it downloads dependencies).
2. Run on a tablet/emulator, or build a test APK: `gradle :app:assembleDebug`
   -> `app/build/outputs/apk/debug/app-debug.apk` (automatically signed with Android's debug key; fine for testing).
3. Release build: create your own keystore (`keytool -genkeypair ...`), add a `signingConfig`, run `gradle :app:assembleRelease`. Keep that key; updates must use the same one.

Installs next to the original (different package id). The original app is never touched.

## First run
1. Sign in with the same server URL, username and password you use in Yuta4K. (Separate session; the original app is unaffected.)
2. Settings -> switch on "I confirm my provider permits downloading".
3. Settings -> optionally choose a download folder (Storage Access Framework; no storage permission is requested). Default is app storage.
4. Settings -> OpenSubtitles: enter your own API key and account (free at opensubtitles.com). No key is bundled.

## Features
- Browse Movies / TV series (Xtream `player_api.php`), search, play via the built-in Media3 player.
- Download button on movie and episode screens with dialog: title, container/quality, estimated size, free space, destination, optional subtitle + language, Start.
- Download Manager: queue (2 concurrent), progress %, speed, size, pause/resume (HTTP Range), cancel, retry, completed list; duplicates blocked unless "Download another copy".
- Completed only after byte count verification; partial files are never listed as completed. Records live in a Room database, interrupted transfers resume on next launch.
- Insufficient storage detected before and during transfer.
- My Downloads: movies and episodes, size, date, play offline (local file, no server contact), resume position, delete (video and subtitle).
- Subtitles: search OpenSubtitles by title/year/TMDB id (season/episode for series), language picker, results list with language/release/format/flags/popularity, tap to download and apply without restarting playback, +/- sync (0.1 s / 0.5 s) for SRT, WebVTT, ASS/SSA, turn off. Downloaded subtitle is stored beside the video, associated in the DB with its language, and auto-loaded offline.

## Files
Gradle: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`
Code (`app/src/main/java/com/yuta4k/companion/`):
- `App.kt` application singletons, shared HTTP client (normal TLS validation)
- `data/SecureStore.kt` encrypted credentials; `data/Db.kt` Room entity/DAO
- `net/Xtream.kt` Xtream client; `net/OpenSubtitles.kt` subtitle API client
- `dl/Storage.kt` SAF/app-storage I/O; `dl/Engine.kt` queue + resumable downloader; `dl/DownloadService.kt` foreground service
- `subs/SubtitleUtil.kt` format detection + time shifting; `subs/SubtitleStore.kt` save/associate/auto-fetch
- `ui/MainActivity.kt`, `BrowseScreens.kt`, `DownloadScreens.kt`, `PlayerActivity.kt`, `Common.kt`

## Security
- Credentials and API keys are stored with EncryptedSharedPreferences. They are never logged, and stream URLs (which embed credentials) are never stored or displayed; error text is sanitised.
- Standard TLS validation is used (the original app trusts all certificates). If your server uses a self-signed certificate, sign-in will fail with a TLS error.
- Cleartext HTTP is allowed because many IPTV servers use it.
- `allowBackup=false`.

## Limitations / things to verify
1. **Not compiled or tested yet** (see status). Nothing in the test checklist has been executed.
2. **Stream URL format**: assumes the standard Xtream paths `/movie/{user}/{pass}/{id}.{ext}` and `/series/...`. The original app's strings are obfuscated, so confirm against your server; change `Xtream.streamUrl` if it differs.
3. **Download permission**: Xtream has no "downloadable" flag. The app relies on your confirmation switch; providers may still block downloads or limit connections (the original login may be dropped if your plan allows one connection and a download runs while you stream).
4. **Subtitles inside the original Yuta4K player cannot be added** without modifying that app. They work in this app's player.
5. **No subtitle preview**: OpenSubtitles counts each download against your daily quota, so a preview would spend quota. Tap a result to apply it; tap another to switch instantly.
6. Subtitle sync is applied by rewriting a shifted copy of the subtitle; quality depends on the subtitle matching your release.
7. Quality/resolution is not reported by Xtream, so only container (MP4/MKV...) and estimated size are shown.
8. Android 14+: a data-sync foreground service can be time-limited by the OS (very long multi-hour queues may pause; they resume on next launch).
9. Folder free space shown is for device storage; SD cards or other SAF volumes may differ.
10. Default app-storage downloads are deleted if the app is uninstalled; choose a folder for durability.
11. HLS/live streams are not downloadable; only direct VOD files.

## Test checklist (run on your tablet)
1 Original Yuta4K still logs in, Live TV, movies, episodes play (unchanged; verify once with companion installed).
2 Companion sign-in works. 3 Browse and play a movie and an episode.
4 Subtitle search returns results (movie and episode). 5 Select one; it applies without restart. 6 +/- sync moves cues.
7 Download a movie and an episode (with and without subtitle). 8 Pause/resume; kill app mid-download, reopen: it resumes.
9 Turn on airplane mode: My Downloads item plays, subtitle auto-loads, position resumes.
10 Delete removes video and subtitle. 11 Restart device/app: records persist. 12 Fill storage: clear error, no "completed" partial file.
