# Changelog

All notable changes to **PLAY** are documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and versioning follows `v6.3.x`.

## [Unreleased]

## [v6.10.0] — 2027-01-01
### Added
- **Official YouTube Embedded Player (`YouTubeApiClient.kt`, `YouTubePlayerActivity.kt`, `YouTubeKeyDialog.kt`, `SecureKeyStore.kt`):**
  - Search YouTube directly inside **PLAY** using the official **YouTube Data API v3** (`videoEmbeddable=true`, `Music` / `All Videos` filter pills) and play results inside a **visible official YouTube IFrame WebView player** with YouTube controls, branding, and landscape fullscreen support.
  - **Bring-Your-Own-Key Security (Zero Hardcoded Secrets):** Users paste their own free Google Cloud YouTube Data API v3 key, stored encrypted on-device with **Android Keystore (`AES-256-GCM`)** in `play_secure_prefs.xml` (excluded from cloud backup & device transfer, and wiped on **Clear All Local Data**).
  - **Strictly ToS-Compliant & Hardened:** Pauses embedded playback automatically on `onPause()` / screen off (no unauthorized background audio-only playback or stream scraping), blocks cleartext/mixed content, disables `file://` & `content://` access, enforces HTTPS-only YouTube/Google domain allowlisting inside `WebView`, and uses zero `addJavascriptInterface`.
  - Accessible from the **Home `▶ YouTube` pill**, **top search results (`Search on YouTube`)**, **navigation drawer (`YouTube (Official Embed)`)**, **overflow menu**, and **Settings → YouTube Embedded Player**.

## [v6.9.0] — 2026-12-31
### Added
- **Cast & Audio Output Switcher (`AudioOutputManager.kt`, `CastOutputDialog.kt`, `PlaybackService.kt`):**
  - Added a **Cast button** (`ic_cast` / `ic_cast_connected`) in the main toolbar, **all 3 Now Playing layouts** (portrait, landscape, tablet `sw600dp`), and **Settings → Audio & Playback**.
  - Opens a rounded dark **Cast & Audio Output** bottom sheet discovering live **TV / HDMI / Cast / Wireless Display**, **Bluetooth** (`A2DP` / `SCO` / `BLE`), **USB Audio / DAC**, **Wired Headphones**, and **Phone Speaker** routes via `MediaRouter` and `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` with live hot-plug updates (`AudioDeviceCallback`).
  - Supports **real in-app output switching** (`MediaRouter.selectRoute()` + `ExoPlayer.setPreferredAudioDevice()`) and automatically reloads the matching per-output EQ profile (`Speaker`, `Wired`, `Bluetooth`, `Cast`).
  - One-tap launchers for **Cast to TV / Smart Display** (Chromecast, Android TV, Fire TV, Samsung & LG TV via `ACTION_CAST_SETTINGS` with Smart View / Display fallback), **System Media Output Switcher** (`LAUNCH_MEDIA_OUTPUT_DIALOG` / Volume Panel on API 29+), and **Bluetooth Devices** (`ACTION_BLUETOOTH_SETTINGS`).
  - Lights up the Cast icon **bright green (`#00E676`)** (`ic_cast_connected`) whenever playing to TV, Cast, Bluetooth, USB, or wired output.
  - Zero extra dependencies, zero tracking, zero new permissions — works seamlessly with both **100% offline songs** and **Live Radio**.

## [v6.8.0] — 2026-12-31
### Added
- **Live Radio Bitrate Quality Filters (`RadioBrowserClient.kt`, `MainActivity.kt`):**
  - Added horizontal **Quality** filter pills (`All kbps` · `320 kbps` · `128 kbps` · `Low (~96 kbps)`) on the Live Radio screen and persisted the selected filter across screen rotations.
  - Switched Live Radio fetching and search to `/json/stations/search` with server-side `is_https=true`, `hidebroken=true`, `order=votes`, `reverse=true`, `limit=50`, plus `bitrateMin`/`bitrateMax` (`320 kbps` → `256–320`, `128 kbps` → `112–160`, `Low (~96 kbps)` → `32–96`), sorting exact target bitrates (`320`, `128`, `96`) first.
  - Filtered saved **Favorites** by the selected bitrate tier locally and added an empty-state **Show All kbps** shortcut.
  - Refreshed Live Radio search box, **Find** button, category chips, and **Retry** button with rounded dark surfaces and WCAG contrast colors.
- **Green Live Radio Indicator Dot (`ResponsiveUi.kt`, `colors.xml`, `MainActivity.kt`, `NowPlayingActivity.kt`, `Adapters.kt`):**
  - Colored the `●` live indicator dot bright status green (`#00E676` / `@color/live_green`) everywhere Live Radio appears: Home quick-action pill, `LIVE RADIO` segmented tab (with dark-emerald `#14291D` active background & `#00E676` border so it pops clearly on all 5 theme accents), Mini-Player title, Now Playing status pill, and queue/track list `LIVE` badges.

## [v6.7.0] — 2026-12-29
### Security & Release Hardening (Pre-Launch Audit Fixes)
- **R8 Minification & Resource Shrinking (`P0`):** Created `app/proguard-rules.pro` and enabled `isMinifyEnabled = true` + `isShrinkResources = true` for release builds; CI now archives `mapping.txt` per release.
- **Play Store Flavor Split (`P0`):** Added `sideload` (keeps `AppUpdater` + `REQUEST_INSTALL_PACKAGES`) and `play` (`app/src/play/AndroidManifest.xml` removes `REQUEST_INSTALL_PACKAGES`, sets `BuildConfig.ENABLE_SELF_UPDATE = false`) product flavors.
- **Strict HTTPS Network Security (`P0`):** Removed global `usesCleartextTraffic="true"`, added `res/xml/network_security_config.xml` forcing HTTPS app-wide, and enforced `https://` for Radio Browser stream URLs & favicons.
- **Privacy Policy & Data Controls (`P0`):** Added [PRIVACY.md](PRIVACY.md) linked from **Settings → Updates & About**, a pre-permission rationale dialog before requesting audio/notification permissions, and **Clear All Local Data** in Settings.
- **Hardened In-App Auto-Updater (`P1`):** Fail-closed SHA-256 verification, HTTPS + GitHub host allowlist on every redirect, **pinned APK signing cert verification** (`f5c7329a…c3b2`), 150 MB size cap, and replaced deprecated `ProgressDialog` with a lifecycle-safe `AlertDialog`.
- **Backup Exclusions & Safe Restore (`P1`):** Added `data_extraction_rules.xml` & `full_backup_content.xml`, wrapped `importBackupJson()` in SQLite transactions with a 5 MB cap, bounded row counts, and strict `https://` URI validation.
- **MediaSession IPC & Playback Errors (`P1`):** Added `MediaSession.Callback.onConnect()` allowlisting trusted controllers, downsampled notification artwork with `inSampleSize`, and surfaced playback errors via Toast instead of skipping silently.
- **Accessibility, Rotation State & Async I/O (`P1`):** Added WCAG luminance-based `ResponsiveUi.onAccentColor()`, lifted `text_muted` to `#90909E`, bumped toolbar/mini-player/track/landscape icon buttons toward `48dp` hit targets, moved SAF imports/backup/restore/lyrics I/O off the main thread onto `Dispatchers.IO`, and added `onSaveInstanceState()` in `MainActivity` & `NowPlayingActivity`.

## [v6.6.0] — 2026-12-29
### Added
- **Universal All-Genre, All-Device Responsive UI Redesign**:
  - **One-Thumb Bottom Navigation Bar** (`Home` · `Library` · `Radio` · `Settings`) anchored safely above the gesture bar, paired with a **Floating Rounded Mini-Player Pill** (`16dp` corners, subtle hairline glass stroke, `10dp` rounded thumbnail, dynamic accent progress bar).
  - **Redesigned Home Screen**: Time-of-day greeting (`Good morning / afternoon / evening`), quick action pills (`Shuffle All`, `Scan Audio`, `Live Radio`, `Equalizer`, `Favorites`), Spotify-style **Quick Resume** compact tile grid (`2–4` columns), **Explore by Mood & Genre** strip (`India`, `Bollywood`, `Pop`, `Rock`, `Lo-Fi`, `Classical`, `Jazz`, `Chill`, `Tamil`, `Telugu`, `Ambient`, `Acoustic`), and dynamic accent-gradient **I'm Feeling Lucky** hero card.
  - **True Responsive Fitting Across Every Screen Size**: Added `SquareFrameLayout` (`1:1` covers on every card & 2×2 playlist collage), `ResponsiveUi` dynamic grid columns (`2` phones → `3` foldables/landscape → `4` tablets → `5` large tablets/desktop), `values-sw600dp/` and `values-sw840dp/` dimension tokens, and a dedicated **tablet side-by-side `layout-sw600dp/activity_now_playing.xml`**.
  - **Modern Visual Language**: Neutral obsidian surfaces (`#0D0D10` / `#1A1A21`) that flatter every genre's artwork, rounded `14–18dp` cards with subtle glass borders, rounded `24dp` portrait Now Playing transport deck (preserving rounded corners during Palette tinting!), tabular time digits, rounded track thumbnails with active accent pill highlight, **grouped `16dp` rounded Settings cards**, and **one-tap EQ preset chips** above the frequency curve.
  - **5 Universal Theme Accents**: Added **Sapphire Blue (`#3B82F6`)** and **Studio Gold (`#F59E0B`)** alongside `Classic Orange`, `PLAY Red`, and `Emerald Green`.

## [v6.5.1] — 2026-12-29
### Added
- **Persistent Release APK Signing** (`app/build.gradle.kts`, `.github/workflows/android-ci.yml`):
  - Configured persistent PKCS12 signing via GitHub Actions Secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) so every release APK from `v6.5.1` onward shares the exact same certificate (`SHA-256: F5:C7:32:9A:...:C3:B2`).
  - CI now builds and publishes signed non-debuggable release APKs (`PLAY-vX.Y.Z.apk`) verified with `apksigner verify --print-certs`.
  - **One-time migration:** Back up playlists/favorites via **Settings → Export Backup (.json)**, install `v6.5.1` once over older ephemeral debug APKs, and every future update installs **in-place** via the in-app auto-updater without losing data.

## [v6.5.0] — 2026-12-29
### Added
- **In-App Auto-Update (GitHub Releases)** (`AppUpdater.kt`, `file_paths.xml`, `AndroidManifest.xml`, `MainActivity.kt`):
  - Automatically checks `sandeep2410/PlayMusic63` latest GitHub Release on launch (throttled to once per hour, silently ignored offline) with an **Auto-Check for Updates** toggle and manual **Check for Updates Now** action in **Settings → Updates & About** and the overflow menu.
  - Downloads the release APK in-app with a live progress dialog, redirect handling, and **SHA-256 checksum verification**, then launches the Android installer via `FileProvider` (`REQUEST_INSTALL_PACKAGES`). Prompts for *"Install unknown apps"* on Android 8+ and resumes install automatically on return.

### Fixed
- **Full Device Audio Scanning & Listing** (`LocalMusicScanner.kt`, `MusicRepository.kt`, `LibraryDatabase.kt`, `FeatureDialogs.kt`, `MainActivity.kt`):
  - Auto-scans device audio on app launch whenever audio permission is already granted so scanned files never disappear after restarting **PLAY**.
  - Removed default `IS_MUSIC != 0`, `30s` minimum duration, and hidden-folder restrictions so **all** audio files on the device (music, downloads, voice recordings, WhatsApp/Telegram audio, ringtones, `.opus`/`.ogg`/`.aac`/`.m4a`/`.amr`/`.flac`/`.wav`/`.mp3`) appear by default. Smart filters remain opt-in under **Settings → Smart Library Filters**.
  - Added a secondary `MediaStore.Files` sweep with deduplication to catch audio files not categorized under `MediaStore.Audio.Media`, plus `RELATIVE_PATH` folder extraction on Android 10+.
  - Tapping **Scan / Import Audio** (drawer), **Scan all device audio** (overflow menu), or **Scan All Audio Files on Device** (Settings) scans asynchronously on `Dispatchers.IO`, displays the exact file count, hides demo tracks when real audio files exist, and opens **`My Library → SONGS`** (case-insensitive sort) so every scanned file is immediately listed.

## [v6.4.1] — 2026-12-28
### Added
- Added creator credit (**Sai sandeep Dinakari**) inside the app (navigation drawer header & **Settings → About**), `LICENSE`, `README.md`, and release notes.

## [v6.4.0] — 2026-12-28
### Added
- **Live Internet Radio (`Radio Browser` API)** (`RadioBrowserClient.kt`, `MainActivity.kt`, `NowPlayingActivity.kt`, `media3-exoplayer-hls`):
  - New **Mixes & Radio** segmented view (`OFFLINE MIXES` / `● LIVE RADIO`) with zero-dependency `Radio Browser` client across multiple mirrors (`de1`, `nl1`, `at1`, `all`).
  - India-first quick categories (`India`, `Top Global`, `Favorites`, `Hindi`, `Bollywood`, `Lo-Fi`, `Chill`, `Tamil`, `Telugu`, `Jazz`, `Classical`, `Rock`, `Pop`, `Electronic`, `Ambient`, `Acoustic`), station search, HLS `.m3u8` support, and SQLite-persisted **Favorite Stations**.
  - Live-aware Now Playing UI (`● LIVE · <format> · <bitrate>` status pill, pinned seekbar showing `LIVE` / country, favorite toggle on thumb-up, thumb-down hidden).
  - Switched `PlaybackService` wake mode to `C.WAKE_MODE_NETWORK` so both CPU and Wi-Fi stay awake during screen-off streaming.
- **Folders Tab & Smart Library Filters** (`LocalMusicScanner.kt`, `MusicRepository.kt`, `DetailActivity.kt`, `FeatureDialogs.kt`):
  - Added 6th library tab **`FOLDERS`** with dedicated folder detail view.
  - Configurable minimum track duration filter (default `30s`) and hidden folders list (default skips `whatsapp`, `callrecordings`, `ringtones`, `notifications`, `alarms`).
- **Crossfade & Playback Speed** (`PlaybackService.kt`, `FeatureDialogs.kt`):
  - Smooth configurable `0–12s` crossfade volume ramp for local tracks and persistent `0.5×–2.0×` playback speed control.
- **Per-Output Equalizer Profiles** (`LibraryDatabase.kt`, `PlaybackService.kt`, `EqualizerActivity.kt`):
  - Automatically saves and loads distinct 5-band EQ, Bass Boost, and Virtualizer settings per audio output (`Bluetooth`, `Wired`, `Speaker`).
- **Mini-Player Gestures**: Swipe left/right to skip next/previous, swipe up to open Now Playing.
- **Theme Accents & AMOLED Black Mode**: Choose `Classic Orange`, `PLAY Signature Red`, or `Emerald Green`, plus true `#000000` AMOLED Black background toggle.
- **JSON Backup & Restore**: SAF export/import of playlists, ratings, stats, favorite stations, EQ profiles, and preferences.
- **Listening Stats (`PLAY Replay`)**: Offline summary showing total plays, estimated minutes listened, top artists, top tracks, unplayed gems, and saved radio stations.
- **Official YouTube Music Handoff**: *Find on YouTube Music* track menu action opening `https://music.youtube.com/search?q=...` (zero scraping, zero DRM/ad bypassing).

### Changed
- Added `android.permission.INTERNET` and `usesCleartextTraffic="true"` strictly for Live Internet Radio streams (Icecast/SHOUTcast/HLS). Local playback remains 100% offline with zero ads or tracking.
- Updated CI workflow (`android-ci.yml`) and `update_docs.py` to reflect Offline Library + Live Radio.

## [v6.3.4] — 2026-12-28
### Fixed
- **Background playback & 30-second / power-button stop bug** (`PlaybackService.kt`, `AndroidManifest.xml`):
  - Added `ExoPlayer.Builder.setWakeMode(C.WAKE_MODE_LOCAL)` plus a backup `PARTIAL_WAKE_LOCK` while playing so pressing the power button or hitting Android's 30-second screen timeout no longer pauses or kills playback.
  - Explicitly promoted `PlaybackService` via `startForegroundService()` + `ServiceCompat.startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)` with a guaranteed `IMPORTANCE_LOW` notification channel (`playmusic63_playback`), `addSession()`, `START_STICKY`, and `android:stopWithTask="false"`.
  - Guarded `AudioEffectsManager` attachment against unset `audioSessionId` and added `onPlayerError` auto-skip so a corrupt local file never halts the entire queue.
- Added **Keep Playing in Background (Battery Settings)** shortcut in Settings to exempt **PLAY** on OEM devices with aggressive battery killers (Xiaomi, Samsung, OnePlus, Vivo, Oppo, Realme).

## [v6.3.3] — 2026-12-28
### Added
- **Dedicated Landscape Now Playing layout** (`layout-land/activity_now_playing.xml`): side-by-side layout with a huge full-height gliding album-sheet deck on the left and a compact slim play bar (`48dp` Play FAB) on the right.
- **Offline Synced & Embedded Lyrics** (`LyricsParser.kt`, `LyricsAdapter.kt`):
  - Loads embedded ID3v2 `USLT` lyrics from local MP3s, sidecar `.lrc` / `.txt` files, user-attached `.lrc` / `.txt` files (`Load .LRC` button, persisted offline), and built-in synced demo lyrics.
  - Glowing active-line highlight, auto-scroll, and tap-to-seek on any timestamped line.
- **Next Song Background Peek**: Softly dimmed backdrop artwork of the next track behind the gliding deck + tappable **`Up next · <Song> — <Artist>`** peek strip right above the seekbar.

### Fixed
- **Edge-to-edge / Status & Notification Bar Safe Fitting** (`WindowInsetsHelper.kt`): Proper `systemBars() | displayCutout()` padding applied across `MainActivity`, `NowPlayingActivity` (portrait & landscape), `DetailActivity`, and `EqualizerActivity`, plus dynamic bottom inset clearance for `miniPlayer`, list host, and FAB so nothing ever merges with the notification bar or gesture bar on Android 7–15/16.
- Refined portrait Now Playing proportions (`56dp` Play FAB, tighter deck padding) so album art sheets are noticeably larger.
- Enhanced `GlidingSheetPageTransformer` easing curve and background sheet visibility for even smoother transitions.
- Added repository documentation overhaul (`README.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `LICENSE`, issue/PR templates, and `.github/scripts/update_docs.py` auto-updater).

## [v6.3.2] — 2026-12-28
**APK:** [`PLAY-v6.3.2-debug.apk`](https://github.com/sandeep2410/PlayMusic63/releases/download/v6.3.2/PLAY-v6.3.2-debug.apk) (`9.94 MB`) · **SHA-256:** `1094ef5fc57a074ba40456dd3011f7df83b61ffbc004b71573cd588a86bc3079`

### Changed
- Rebranded app display name to **`PLAY`** across Android launcher label, toolbar, settings, and Gradle project name.
- Integrated custom **`PLAY`** launcher icon across `mdpi`–`xxxhdpi` (`ic_launcher.png`, `ic_launcher_round.png`), adaptive icon layers (`ic_play_fg.png` safe-zone fitted over `ic_play_bg.jpg`), and navigation drawer header badge (`ic_play_badge.jpg`).
- Updated GitHub Actions release artifact naming to `PLAY-${TAG}-debug.apk`.

## [v6.3.1] — 2026-12-28
**APK:** [`PlayMusic63-v6.3.1-debug.apk`](https://github.com/sandeep2410/PlayMusic63/releases/download/v6.3.1/PlayMusic63-v6.3.1-debug.apk) (`9.47 MB`) · **SHA-256:** `116273f09af16e429182704893a9d5ca54279c69a9df83cdb440e7300f8185c7`

### Added
- **Spotify-proportioned stacked album deck** on Now Playing (`ViewPager2` + `GlidingSheetPageTransformer`) with tactile gliding sheet-after-sheet transitions, tilt, and elevation shadows.
- **Full notification bar artwork & status bar tint updates**: `DefaultMediaNotificationProvider` with embedded scaled JPEG `artworkData`, smooth `ValueAnimator.ofArgb` cross-fade across top bar, deck, status bar, and navigation bar, and `WindowInsetsControllerCompat` light icon handling.
- **Mini-player sheet-glide animation** when switching tracks.
- **Device-adaptive 5-band Equalizer** using equal-weighted vertical slider columns fitting phones and tablets of any width.

### Fixed
- Moved demo WAV audio generation to a background coroutine (`Dispatchers.IO`) to prevent cold-start ANR/freezes.
- Added LRU downsampled bitmap cache and Palette color cache in `ArtworkLoader`.
- Synchronized `QueueAdapter.moveItem()` with `ItemTouchHelper` dragging to prevent mid-drag resets.
- Attached full `MediaMetadata` on `Play next` and `Add to queue` items for consistent lockscreen/notification display.
- Replaced fragile cross-scroll `CoordinatorLayout` anchor with reliable `FrameLayout` seam-straddling FAB on Detail screens.
- Added `OnBackPressedCallback` handling for drawer and search dismissal.

## [v6.3.0] — 2026-12-28
### Added
- Initial offline Android Kotlin app modeled after Google Play Music v6.3 in Dark Mode.
- Full-height Navigation Drawer, Listen Now, Recents, My Library (`PLAYLISTS` · `ARTISTS` · `ALBUMS` · `SONGS` · `GENRES`), Auto-Playlists, Offline Mixes, Detail pages, Persistent Mini-Player, Now Playing, Draggable Queue, Equalizer, and Sleep Timer.
- Media3 ExoPlayer `MediaSessionService`, native SQLite `LibraryDatabase`, `MediaStore` scanner + SAF importer, and 6 built-in stereo WAV demo tracks.
