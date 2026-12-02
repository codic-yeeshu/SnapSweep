# SnapSweep

A lightweight, AMOLED dark-mode native Android app for cleaning up accumulated photos in configurable batches — without per-photo deletion popups.

## What It Does

- **Swipe in batches**: Swipe right to keep, swipe left to stage for Android Trash. Zero confirmation popups while swiping.
- **Batch review & single Trash commit**: At the end of each batch, review staged photos in a scrollable grid, tap to rescue any photo, long-press for full-screen preview, see total storage to be freed, and move the rest to Android Trash (30-day safety net) with a single system prompt.
- **Built for fast triage**: Undo last swipe, pinch-to-zoom on cards, subtle metadata overlay (date, folder, file size), and one-tap native Android image sharing.
- **Resume anytime**: Every swipe saves immediately to local SQLite so closing mid-batch picks up right where you left off.
- **Configurable in Settings**: Adjust batch size (`5–100`, default `30`), toggle newest/oldest first, filter specific folders/albums, or reset reviewed history.

## Tech Stack

- Native Android (Kotlin, Jetpack Compose, Material 3, Coil)
- Local SQLite (`SQLiteOpenHelper`) & `SharedPreferences` — no heavy ORM or DI frameworks (~2.4 MB release APK)
- Requires **Android 11+ (API 30+)** for `MediaStore.createTrashRequest`

## Build & Install

Requires JDK 21 and an Android SDK configured in `local.properties` (`sdk.dir=...`).

```bash
# Run unit tests
./gradlew testDebugUnitTest

# Build release APK (outputs app/build/outputs/apk/release/app-release.apk)
./gradlew assembleRelease

# Install or update in-place over USB (preserves local DB & settings)
adb install -r app/build/outputs/apk/release/app-release.apk
```

## License

[MIT](LICENSE)
