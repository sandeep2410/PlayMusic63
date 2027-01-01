# Privacy Policy — PLAY

**Last updated:** December 29, 2026  
**Creator:** Sai sandeep Dinakari  
**Package ID:** `com.playmusic63.offline`  
**Source Code:** https://github.com/sandeep2410/PlayMusic63

**PLAY** is designed to keep your listening history, playlists, and audio files completely private on your device.

## Data We Collect
- **None.** PLAY has **no user accounts, no analytics, no advertising SDKs, no crash telemetry uploads, and no tracking.**

## Permissions & Why They Are Used
- **Audio / Media Storage (`READ_MEDIA_AUDIO` / `READ_EXTERNAL_STORAGE`):** Strictly to scan and play audio files stored on your device. Nothing leaves your device.
- **Notifications (`POST_NOTIFICATIONS`):** Strictly to show ongoing media playback controls in the notification shade and lock screen.
- **Foreground Service & Wake Lock (`FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK`):** Strictly to keep audio playing smoothly when your screen is off or you switch apps.
- **Internet (`INTERNET`):** Used **solely** for:
  1. Optional ad-free **Live Internet Radio** station discovery and HTTPS audio streaming via the public **Radio Browser** API (`api.radio-browser.info`).
  2. Checking **GitHub Releases** (`api.github.com` / `github.com`) for newer **PLAY** app versions (can be disabled anytime in **Settings → Auto-Check for Updates**).
  3. Optional **Official YouTube Embedded Player** (`googleapis.com` / `youtube.com` / `ytimg.com`), **only** if you enter your own Google Cloud YouTube Data API v3 key and explicitly search or play a video. Your API key is stored encrypted with **Android Keystore (`AES-256-GCM`)**, excluded from cloud backups, and never shared anywhere else.
- **Install Packages (`REQUEST_INSTALL_PACKAGES`, sideload builds only):** Strictly to let you install a verified **PLAY** update APK downloaded from GitHub Releases (omitted from the Google Play build flavor).

## Local Storage & Deleting Your Data
- Playlists, favorites, ratings, play counts, EQ profiles, and settings are stored **locally** in SQLite/SharedPreferences on your device.
- You can export/restore your own JSON backup anytime, remove your YouTube API key in **Settings → YouTube Embedded Player**, or erase all local app data in **Settings → Library, Filters & Backup → Clear All Local Data** (or by uninstalling the app).

## Contact
For privacy questions or security reports, please open an issue at https://github.com/sandeep2410/PlayMusic63/issues.
