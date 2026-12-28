<div align="center">
  <img src="assets/play-logo.png" alt="PLAY Logo" width="120" height="120" />

  <h1>PLAY</h1>
  <p><strong>100% Offline, Ad-Free Android Music Player</strong></p>
  <p>Google Play Music 6.3 dark-mode library meets a Spotify-proportioned gliding album-sheet deck, dynamic album-art tinting, live notification bar artwork, and a device-adaptive 5-band Equalizer.</p>

  <p>
    <a href="https://github.com/sandeep2410/PlayMusic63/releases/latest"><img src="https://img.shields.io/github/v/release/sandeep2410/PlayMusic63?color=FF5722&label=Latest%20Release" alt="Latest Release" /></a>
    <a href="https://github.com/sandeep2410/PlayMusic63/actions/workflows/android-ci.yml"><img src="https://github.com/sandeep2410/PlayMusic63/actions/workflows/android-ci.yml/badge.svg" alt="Android CI" /></a>
    <img src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024%E2%80%9335)-3DDC84?logo=android&logoColor=white" alt="Android API 24+" />
    <img src="https://img.shields.io/badge/Internet%20Permission-None%20(100%25%20Offline)-1E1E21" alt="100% Offline" />
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="MIT License" /></a>
  </p>

  <p>
    <a href="https://github.com/sandeep2410/PlayMusic63/releases/latest"><strong>Download Latest APK</strong></a> ·
    <a href="#versions--apk-downloads">All Versions</a> ·
    <a href="CHANGELOG.md">Changelog</a> ·
    <a href="https://github.com/sandeep2410/PlayMusic63/issues">Report a Bug</a>
  </p>
</div>

<p align="center">
  <img src="assets/artwork-showcase.jpg" alt="Built-in demo album artwork showcase" width="100%" />
</p>

---

<!-- LATEST_DOWNLOAD_START -->
## Download Latest APK

> **PLAY `v6.3.4`** · Released `2026-12-28` · `9.96 MB` · **Zero `INTERNET` permission**

- **Direct APK Download:** [`PLAY-v6.3.4-debug.apk`](https://github.com/sandeep2410/PlayMusic63/releases/download/v6.3.4/PLAY-v6.3.4-debug.apk)
- **Release Page:** [github.com/sandeep2410/PlayMusic63/releases/tag/v6.3.4](https://github.com/sandeep2410/PlayMusic63/releases/tag/v6.3.4)
- **Package ID:** `com.playmusic63.offline` (`minSdk 24` / `targetSdk 35`)
- **SHA-256:** `d166d8e8c3bbbd06e96ea1a5e9581d88d28ed5f3b21d1916edcce734df3afad2`
<!-- LATEST_DOWNLOAD_END -->

### Install on Android
1. Download the latest APK using the link above.
2. Open the downloaded file on your phone (enable **Install unknown apps** for your browser if prompted).
3. Launch **PLAY** and grant audio permission (`READ_MEDIA_AUDIO` on Android 13+) to scan your local library.

---

## Versions & APK Downloads

This table is **automatically updated by GitHub Actions on every release tag (`v*`)**.

<!-- RELEASES_TABLE_START -->
| Version | Date | APK File | Size | SHA-256 (Prefix) | Release Notes |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`v6.3.4`** *(Latest)* | `2026-12-28` | [`PLAY-v6.3.4-debug.apk`](https://github.com/sandeep2410/PlayMusic63/releases/download/v6.3.4/PLAY-v6.3.4-debug.apk) | `9.96 MB` | `d166d8e8c3bbbd06…` | [Notes](https://github.com/sandeep2410/PlayMusic63/releases/tag/v6.3.4) |
| **`v6.3.3`** | `2026-12-28` | [`PLAY-v6.3.3-debug.apk`](https://github.com/sandeep2410/PlayMusic63/releases/download/v6.3.3/PLAY-v6.3.3-debug.apk) | `9.96 MB` | `e9a8d8c612149166…` | [Notes](https://github.com/sandeep2410/PlayMusic63/releases/tag/v6.3.3) |
| **`v6.3.2`** | `2026-12-28` | [`PLAY-v6.3.2-debug.apk`](https://github.com/sandeep2410/PlayMusic63/releases/download/v6.3.2/PLAY-v6.3.2-debug.apk) | `9.94 MB` | `1094ef5fc57a074b…` | [Notes](https://github.com/sandeep2410/PlayMusic63/releases/tag/v6.3.2) |
| **`v6.3.1`** | `2026-12-28` | [`PlayMusic63-v6.3.1-debug.apk`](https://github.com/sandeep2410/PlayMusic63/releases/download/v6.3.1/PlayMusic63-v6.3.1-debug.apk) | `9.47 MB` | `116273f09af16e42…` | [Notes](https://github.com/sandeep2410/PlayMusic63/releases/tag/v6.3.1) |
<!-- RELEASES_TABLE_END -->

See [CHANGELOG.md](CHANGELOG.md) for detailed release notes across every version.

---

## Features

### Interface & Experience
- **Google Play Music 6.3 Dark Mode UI** — Charcoal Material surfaces (`#121212` / `#1E1E21`), signature `#FF5722` accents, full-height slide-out navigation drawer with vinyl backdrop, and custom **PLAY** adaptive icon.
- **Spotify-Proportioned Stacked Album Deck** — Rounded (`12dp`), elevated album-art sheets inside a `ViewPager2` with a custom `GlidingSheetPageTransformer`. Swipe, tap Next/Prev, jump from the queue, or let a track auto-advance and the outgoing sleeve smoothly glides off while queued sleeves rise from behind.
- **Dynamic Palette Tinting** — Extracts dominant & vibrant colors from the active album art using AndroidX `Palette` and smoothly cross-fades the Now Playing top bar, bottom transport deck, status bar, navigation bar, seekbar, and circular Play/Pause FAB.
- **Live Notification Bar & Lockscreen Controls** — Powered by `Media3` `DefaultMediaNotificationProvider` with embedded scaled JPEG `artworkData` bytes so the Notification Shade, Quick Settings Media Card, Lockscreen, and Bluetooth displays always show crisp artwork, track metadata, and playback controls.
- **Exact Classic Library Architecture**
  - **Listen Now:** *I'm Feeling Lucky* instant offline mix, recent activity grid, and top tracks.
  - **Recents:** Recently played albums & collections.
  - **My Library:** Scrollable uppercase tabs in exact GPM 6.x order — **`PLAYLISTS` · `ARTISTS` · `ALBUMS` · `SONGS` · `GENRES`**.
  - **Auto-Playlists:** *Thumbs up*, *Last added*, *Offline imports*, and *Most played*, plus custom playlists with **2×2 collage artwork**.
  - **Album / Artist / Genre / Playlist Detail:** Full-bleed hero cover, Palette-tinted header band, and seam-straddling orange Play FAB.
  - **Offline Mixes:** Instant genre/mood radio stations generated completely locally.
  - **Mini-Player (60dp):** Flush square artwork with mini sheet-glide transition and a razor-thin top orange progress bar.
  - **Draggable Play Queue:** Reorder with `ItemTouchHelper` drag handles (`≡`), swipe to remove, Save as Playlist, or Trim to current track.

### Audio & Offline Engine
- **Media3 ExoPlayer** foreground `MediaSessionService` with gapless playback and headset/noisy-audio handling.
- **Local Library Scanning** via `MediaStore` + **SAF multi-file audio importer** (`MP3`, `FLAC`, `M4A`, `WAV`, `OGG`, `AAC`, `OPUS`) with `MediaMetadataRetriever` metadata and embedded album-art extraction.
- **Device-Adaptive 5-Band Equalizer** — Equal-weighted vertical slider columns (`60Hz`, `230Hz`, `910Hz`, `3.6kHz`, `14kHz`) that fit every phone and tablet width cleanly, live bezier frequency response curve (`EqCurveView`), presets (`Flat`, `Normal`, `Bass Boost`, `Rock`, `Pop`, `Jazz`, `Classical`, `Hip Hop`, `Dance`, `Vocal`, `Custom`), **Bass Boost**, and **Virtualizer**.
- **Sleep Timer** — `5 / 15 / 30 / 45 / 60 min`, *End of track*, and optional 10-second gentle fade-out.
- **Instant First-Launch Playback** — 6 built-in stereo WAV demo loops generated asynchronously on a background thread (`Dispatchers.IO`) so playback works immediately with zero local MP3s and zero startup freeze.
- **Privacy First** — **No `INTERNET` permission**, no cloud account, no analytics, no ads.

---

## Tech Stack

| Layer | Technology |
| :--- | :--- |
| Language & UI | Kotlin · Android Views + ViewBinding · Material Components `1.12.0` |
| Audio Engine | `androidx.media3:media3-exoplayer:1.4.1` · `media3-session:1.4.1` |
| Transitions | `ViewPager2` + custom `GlidingSheetPageTransformer` · `ValueAnimator` |
| Color Extraction | `androidx.palette:palette-ktx:1.0.0` (with in-memory LRU + Palette cache) |
| Audio Effects | Native Android `Equalizer`, `BassBoost`, and `Virtualizer` |
| Local Database | Native SQLite (`SQLiteOpenHelper`) — playlists, ratings, stats, imports |
| CI / Releases | GitHub Actions (`gradle 8.8`, JDK 17) with auto-updated `README.md` |

---

## Repository Structure

```text
.
├── .github/
│   ├── ISSUE_TEMPLATE/        # Bug report & feature request templates
│   ├── PULL_REQUEST_TEMPLATE.md
│   ├── scripts/update_docs.py # Auto-updates README downloads table on release
│   └── workflows/android-ci.yml
├── app/
│   └── src/main/
│       ├── java/com/playmusic63/offline/
│       │   ├── audio/         # PlaybackService, AudioEffectsManager
│       │   ├── data/          # Models, LibraryDatabase, MusicRepository, Scanner, Demo WAVs
│       │   └── ui/            # Main, NowPlaying, Detail, Equalizer, Adapters, EqCurveView
│       └── res/               # Dark Material layouts, icons, adaptive PLAY launcher icon
├── assets/                    # README logo & built-in artwork showcase
├── CHANGELOG.md
├── CONTRIBUTING.md
├── LICENSE
└── README.md
```

---

## Build from Source

```bash
git clone https://github.com/sandeep2410/PlayMusic63.git
cd PlayMusic63
gradle assembleDebug --no-daemon
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`

### Creating a New Release (Automated)
Every version tag push automatically builds the APK, verifies it with `apksigner` / `aapt2`, creates the GitHub Release with the APK attached, **and updates the Download Latest APK box and Versions table in `README.md`**:

```bash
git tag v6.3.3
git push origin v6.3.3
```

---

## Contributing & License

Contributions are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request.
Released under the [MIT License](LICENSE).
