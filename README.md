# Play Music 6.3 — Offline Dark Mode Player

A completely offline, ad-free Android music player modeled after **Google Play Music v6.3** (2016 Material Design) in **Dark Mode** with **dynamic Palette album-art tinting on Now Playing**, built in Kotlin with Media3 ExoPlayer.

## Features

- **Authentic GPM 6.3 Interface (Dark Charcoal + Signature Orange `#FF5722`)**
  - Full-height slide-out **Navigation Drawer** with analog vinyl header backdrop, GPM headphone badge, offline stats, and `Downloaded only` switch.
  - **Listen Now**: *I'm Feeling Lucky* instant offline mix, mood quick-pick chips, horizontal *Recent Activity* carousel, and *Top Tracks*.
  - **Recents**: Recently played albums & playlists grid.
  - **My Library**: Scrollable uppercase tabs in exact GPM 6.x order — **`PLAYLISTS` · `ARTISTS` · `ALBUMS` · `SONGS` · `GENRES`**.
  - **Auto-Playlists**: *Thumbs up*, *Last added*, *Offline imports*, and *Most played*, plus custom playlists with **2×2 collage artwork**, M3U export, and orange `+` FAB.
  - **Album / Artist / Genre / Playlist Detail**: Full-bleed hero artwork, Palette-tinted header band, and the iconic **orange Play FAB straddling the cover seam**.
  - **Offline Mixes**: Zero-internet smart radio stations generated from local genres, moods, and ratings.
  - **Persistent 60dp Mini-Player**: Flush left square artwork, razor-thin top orange progress bar, Play/Pause & Next.
  - **Full-Screen Now Playing**: Dynamic `Palette` album-art tinting on top bar, seekbar, transport deck, and circular Play/Pause FAB. Exact GPM 6.3 control order (`Thumbs Down` · `Previous` · `Play/Pause` · `Next` · `Thumbs Up`), plus `Shuffle`, `Repeat (Off/All/One)`, and live `Sleep Timer` pill.
  - **Draggable Play Queue**: Reorder with `ItemTouchHelper` drag handles (`≡`), swipe to remove, Save as Playlist, or Trim to current track.

- **100% Offline Audio Engine**
  - **Media3 ExoPlayer** foreground `MediaSessionService` with lockscreen/notification & headset controls.
  - Supports **MP3, FLAC, M4A, WAV, OGG, AAC, OPUS**.
  - Automatic **MediaStore** device scanner + manual **SAF multi-file audio importer** with `MediaMetadataRetriever` metadata & embedded cover extraction.
  - **6 Built-in Musical Demo Tracks**: Generated on first launch as stereo WAV files inside `filesDir/demo_tracks/` so playback works immediately with zero local MP3s.
  - **Real 5-Band Equalizer + Bass Boost + Virtualizer**: Attached directly to ExoPlayer's audio session with presets (`Flat`, `Normal`, `Bass Boost`, `Rock`, `Pop`, `Jazz`, `Classical`, `Hip Hop`, `Dance`, `Vocal`, `Custom`) and a live frequency curve canvas view.
  - **Sleep Timer**: 5 / 15 / 30 / 45 / 60 min, *End of track*, and optional 10-second gentle fade-out.
  - **Zero Network Permission**: This app does not request `INTERNET`.

## Tech Stack

- Kotlin · Android Views + ViewBinding · Material Design Components 1.12
- Media3 ExoPlayer 1.4.1 & MediaSessionService
- AndroidX Palette API (`palette-ktx`)
- Native SQLite (`SQLiteOpenHelper`) for playlists, ratings, play counts, recents, and imported tracks
- Android `Equalizer`, `BassBoost`, and `Virtualizer` AudioEffects

## Build

```bash
gradle assembleDebug
```

Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`
