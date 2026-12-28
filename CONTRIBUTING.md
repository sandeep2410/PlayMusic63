# Contributing to PLAY

Thank you for helping improve **PLAY**!

## Guidelines
- **Offline-First & Zero Bloat:** Local playback must work 100% offline. `android.permission.INTERNET` is permitted strictly for opt-in open Live Internet Radio streams (`Radio Browser`) — do not add analytics, ads, tracking, or unofficial scraping SDKs.
- **Keep It Clean:** Match existing Kotlin code style (`ViewBinding`, `MaterialComponents`, dark surface tokens in `colors.xml`).
- **Test Your Build:** Ensure `gradle assembleDebug --no-daemon` succeeds with zero errors before opening a pull request.

## Pull Request Flow
1. Fork or branch from `main`: `git checkout -b feat/your-change`
2. Make focused changes and verify the APK builds locally.
3. Update `CHANGELOG.md` under `[Unreleased]` for user-visible changes.
4. Open a PR describing what changed and include screenshots for UI tweaks.

## Versioning & Releases
Releases are fully automated via GitHub Actions on `v*` tags:
1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Move `[Unreleased]` entries in `CHANGELOG.md` into the new version heading.
3. Tag and push:
   ```bash
   git tag v6.4.0
   git push origin main v6.4.0
   ```
GitHub Actions builds the APK, publishes the release, and automatically updates `README.md` with the new download link, file size, and SHA-256 checksum.
