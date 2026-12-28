# Changelog

All notable changes to **PLAY** are documented in this file.
Format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and versioning follows `v6.3.x`.

## [Unreleased]
- Repository documentation overhaul (`README.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `LICENSE`, issue/PR templates).
- Automated CI step (`.github/scripts/update_docs.py`) that updates `README.md` with the latest APK link, file size, SHA-256 checksum, and full Versions & Downloads table on every release tag push.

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
