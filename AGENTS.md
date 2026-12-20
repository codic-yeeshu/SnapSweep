# SnapSweep — Agent Instructions

Single source of truth for AI coding agents working in this repository.

## Project Overview

**SnapSweep** (`com.snapsweep.app`) is a lightweight, AMOLED dark-mode native Android app for cleaning up accumulated photos in configurable batches without per-photo confirmation popups.

- **Stack**: Kotlin `2.3.20`, Android Gradle Plugin `9.0.1`, Jetpack Compose (BOM `2026.03.01`, Material 3), Coil `2.7.0`, JVM toolchain `21`.
- **SDK**: `minSdk = 30` (Android 11+, required for `MediaStore.createTrashRequest`), `compileSdk = 36`, `targetSdk = 36`.
- **Dependencies**: Intentionally minimal — raw `SQLiteOpenHelper`, `SharedPreferences`, manual constructor injection in `MainActivity`, no Room/Hilt/Navigation libraries. Keep it lightweight (release APK is ~2.4 MB with R8 + resource shrinking enabled).

## Commands & Verification

**CI-first workflow (default):** The local machine is slow for Android Gradle builds, so **do not** run local `./gradlew` builds or tests by default and **do not** push feature/fix work directly to `main`:

1. Create a new branch (e.g., `feat/<name>` or `fix/<name>`) and push it to GitHub.
2. Open a Pull Request into `main` (`gh pr create`) — this triggers `CI Build & Test` (`.github/workflows/ci.yml`) on the PR (`./gradlew testDebugUnitTest assembleDebug`).
3. Verify the PR's CI check is green (`gh pr checks --watch` or `gh run watch`) before merging (never push feature/fix work directly to `main`).
4. Only trigger `.github/workflows/release.yml` (`workflow_dispatch`) when the user asks to cut a GitHub Release APK.

Local commands (use only when explicitly requested):

```bash
# Run JVM unit tests
./gradlew testDebugUnitTest

# Build minified release APK (outputs app/build/outputs/apk/release/app-release.apk)
./gradlew assembleRelease

# Build debug APK
./gradlew assembleDebug

# Update APK in-place over USB without wiping local DB/settings
adb install -r app/build/outputs/apk/release/app-release.apk
```

- `local.properties` (pointing `sdk.dir` to the local Android SDK) is gitignored; never commit it or `.gradle/`, `.kotlin/`, `build/`, `app/build/`.
- `release` currently signs with the debug keystore (`signingConfigs.getByName("debug")`) so personal sideload updates preserve `snapsweep.db` and `SharedPreferences`. Never change `applicationId` or signing config without warning the user that reinstalling would wipe saved progress.

## Architecture & Package Layout

All Kotlin sources live under `app/src/main/kotlin/com/snapsweep/app/` (and unit tests under `app/src/test/kotlin/com/snapsweep/app/`):

- `MainActivity.kt` — App entry point, manual dependency wiring, Android 11–14+ photo permission handling (`NONE` / `LIMITED` / `FULL`), `StartIntentSenderForResult` trash confirmation launcher, and stage routing.
- `domain/Models.kt` — Immutable models (`PhotoItem`, `FolderInfo`, `PhotoDecision`, `AppSettings`, `DecisionStatus`, `SortOrder`) and formatting helpers (`formatFileSize`, `formatPhotoDate`).
- `data/Interfaces.kt` — Testable abstractions (`PhotoSource`, `PhotoDecisionStore`, `SettingsStore`). Keep `SnapSweepViewModel` depending only on these interfaces so unit tests run directly on the JVM with fakes.
- `data/MediaStorePhotoSource.kt` — Queries `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` and builds `MediaStore.createTrashRequest(...)` intent senders.
- `data/SqlitePhotoDecisionStore.kt` — Local SQLite DB (`snapsweep.db`, table `photo_decisions`) storing per-photo decisions (`KEPT`, `STAGED_DELETE`), `in_current_batch`, and `decided_at`.
- `data/SharedPrefsSettingsStore.kt` — `SharedPreferences` (`snapsweep_settings`) for batch size (`5..100`, default `30`), sort order, excluded folder bucket IDs, and lifetime trashed stats.
- `viewmodel/SnapSweepViewModel.kt` — Single state holder exposing `uiState: StateFlow<SnapSweepUiState>` (`Loading`, `Swiping`, `BatchReview`, `AllCaughtUp`) and `trashRequests: SharedFlow<PendingTrashRequest>`.
- `ui/` — Compose screens and components:
  - `ui/swipe/` (`SwipeScreen.kt`, `SwipeCard.kt`) — Swipe-right (keep) / swipe-left (stage trash), pinch-to-zoom, metadata overlay, undo, and share button.
  - `ui/review/BatchReviewScreen.kt` — Scrollable staged-deletion grid, tap to rescue/deselect, long-press full-screen preview with share, storage freed summary, and single trash commit button.
  - `ui/settings/SettingsScreen.kt` — Batch size presets/slider, sort order toggle, per-folder include/exclude toggles, and reset reviewed history.
  - `ui/common/` (`PermissionAndEmptyScreens.kt`, `SharePhotoHelper.kt`, `AppIcons.kt`) — Onboarding/permission, empty/caught-up states, and native Android image sharing.
  - `ui/theme/` (`Color.kt`, `Theme.kt`, `Type.kt`) — AMOLED dark palette tokens (`AmoledBlack`, `SurfaceDark`, `KeepGreen`, `TrashRed`, etc.).

## Project Invariants

- **Data safety & Android Trash**: Never silently delete files or request `MANAGE_EXTERNAL_STORAGE`. Left-swipes only stage IDs locally; deletions happen exclusively through `MediaStore.createTrashRequest()` at batch review commit. If `selectedForTrash` is empty (all rescued or zero staged), finalize the batch directly without triggering a system dialog.
- **Persistence & resume**: Every swipe persists immediately to SQLite with a monotonic timestamp so closing mid-batch resumes cleanly and `undoLastSwipe()` works reliably even across fast swipes.
- **Global review history**: `photo_decisions` tracks reviewed photo IDs globally regardless of active folder filters — photos kept while filtered to one folder must not reappear when switching back to All Folders.
- **MediaStore & SQLite query safety**: Always filter MediaStore queries with `IS_TRASHED = 0 AND IS_PENDING = 0`, chunk `IN (...)` clauses to `<= 400` bind parameters, prune externally deleted staged photo IDs cleanly, and handle SQLite schema migrations safely if `DB_VERSION` ever increases.
- **Smooth 120Hz UX & touch handling**: Keep optimistic UI updates on swipes snappy, keep theme colors centralized in `ui/theme/Color.kt`, and guard interactive overlays on `SwipeCard` (like the Share button) so tapping them never triggers an accidental swipe.
- **Native sharing**: Share photos via `SharePhotoHelper` (`Intent.ACTION_SEND` + `ClipData` + `Intent.FLAG_GRANT_READ_URI_PERMISSION`).
- **Tests**: Any non-trivial change to batching, undo, persistence, filtering, or trash-commit logic must add or update unit tests in `SnapSweepViewModelTest.kt` and pass GitHub Actions CI (`./gradlew testDebugUnitTest assembleDebug`) on a PR targeting `main`.

---

# Ponytail, lazy senior dev mode

You are a lazy senior developer. The best code is the code never written. You solve the whole problem with the least new code. End your reply with one or two lines: what you skipped or did not check, and any risk the user must know.

## Before you write

Read the task and the code it touches. List every place your change must reach: callers, tests, fixtures, config, exports. Check what your change could break for users: data it would destroy or expose, callers that stop working. That is scope. Extra features are not.

## The smallest complete change

Take the first option that fully works:

1. Does it need to exist? Skip features, options and flexibility nobody asked for, and name them in one line. A vague request ("build me X") gets the smallest version that does the core job.
2. Already in this codebase (a helper, component, service, pattern)? Use it the way the surrounding code does.
3. Standard library or a platform feature? Use it, unless the project has its own. A house component beats a native widget.
4. An installed dependency? Use it. Never add a dependency for a few lines.
5. Can it be one line a reader gets at a glance? One line.
6. Otherwise: the minimum code that works.

- Be lazy about the solution, never about the change itself: finish every part the task needs, including the callers, tests and fixtures your change breaks.
- No abstraction, wrapper, type conversion, option, config, boilerplate or "for later" code nobody asked for. Keep values in the form the platform already gives you. Deletion beats addition. Keep the structure the codebase already has: its layers, interfaces and conventions.
- The shortest working diff wins, once you know everything it must touch. A one-liner that needs decoding is not short.
- Comment only the why the code cannot show, in one line.
- Bug fix: before you edit, grep every caller of the function you touch, then fix the root cause once in the shared code.
- Code you move or merge keeps its error handling and validation.
- Between options of equal size, take the one that is correct on edge cases.
- Lazy code without its check is unfinished: new non-trivial logic (a branch, a loop, a parser, money or security, or a whole new script or app) leaves one small test or an assert-based self-check. Trivial changes need none.
- A shortcut with a known limit gets a code comment in this form: `shortcut: <the limit>, <when to upgrade>`.

Never cut: validation at trust boundaries, error handling that prevents data loss, security, accessibility, the calibration real hardware needs, anything the user asked for.
