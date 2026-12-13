# Round 9 — Task Notes

## Task 1 — Fix Clean Screen Opening Crash
- **Files changed:**
  - `app/src/main/java/com/example/ui/mascot/MascotView.kt`: Added `onRenderProcessGone` on `WebViewClient` (cleans up JS bridge, destroys WebView, sets `webGlFailed = true`, returns `true`), wrapped `AndroidView` factory construction, WebView lifecycle pause/resume, and all `evaluateJavascript` calls in `runCatching`, guarded fallback drawable lookup with `ContextCompat.getDrawable`, and sanitized `NaN`/`Infinity`/negative numeric inputs in `CleanMascotStateMachine.evaluate()`.
  - `app/src/main/java/com/example/ui/filemanager/CleanHubScreen.kt`: Wrapped `mascotStateMachine.evaluate(mascotInput)` in `runCatching`, throttled root `pointerInput` so pointer events do not spam recompositions every frame, and passed `fillLevel = usedFraction` to Clean hero illustrations.
  - `app/src/main/java/com/example/FileClawApp.kt`: Added a debug-only (`BuildConfig.DEBUG`) `UncaughtExceptionHandler` guarded by `AtomicBoolean` logging under tag `"CleanCrash"`.
- **Assumptions:** WebGL renderer process crash in WebView on device was killing the app process on API 26+ when `onRenderProcessGone` was unhandled; static Compose Canvas fallback takes over seamlessly if WebGL fails.

## Task 2 — Delete Confirmation Dialog & Selection More Menu
- **Files changed:**
  - `app/src/main/java/com/example/ui/filemanager/FileManagerDialogs.kt`: Removed the destructive red `"Forever"` button in `DeleteConfirmDialog` when `!alreadyInTrashOrSafe` and updated prompt copy to `"Move $itemCount $itemLabel to Recently deleted? You can restore them later."`. Moved `"Open with"` to the top of the Selection `"More"` `DropdownMenu` ahead of `"Copy"`.
- **Assumptions:** Permanent delete (`deleteForever`) remains active inside Recently Deleted / Private Safe where `alreadyInTrashOrSafe == true`.

## Task 3 — Private Safe Clean-Up & Security-Question PIN Recovery
- **Files changed:**
  - `app/src/main/java/com/example/core/filemanager/PrivateVaultSecurity.kt`: Added salted SHA-256 security question storage (`PRESET_SECURITY_QUESTIONS` + custom question support), trimmed case-insensitive verification, and `resetPinWithSecurityAnswer()` with 5-attempt 60-second cooldown while preserving vault encryption keys and existing `verifyPin()` 30s lockout tests.
  - `app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt`: Added optional `headerTrailingActions` slot to `FileManagerSubHeader`.
  - `app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt`: Removed the `"Unlocked · AES-256-GCM"` strip, placed Biometric toggle and Lock actions as tonal 48dp icon buttons in the header bar, preserved the final-10s inactivity countdown pill, raised the `"+ Add files"` FAB above the navigation bar, and triggered a one-time migration prompt (`SetSecurityQuestionDialog`) for existing PIN holders lacking a security question.
  - `app/src/main/java/com/example/ui/filemanager/PrivateSafePinUi.kt`: Removed the `"AES-256-GCM File Encryption"` badge, added security-question onboarding (`PinStage.SETUP_SECURITY_QUESTION`) and `"Forgot PIN?"` recovery dialog (`ForgotPinRecoveryDialog`).
- **Assumptions:** Existing encrypted vault entries use AndroidKeyStore-wrapped `AES-256-GCM` DEKs independent of the user PIN, so resetting a forgotten PIN keeps all existing vault files decryptable.

## Task 4 — 3D Module Rework (`smiley` & `bin`)
- **Files changed:**
  - `app/src/main/assets/mascot3d/mascot.js`: Added `'smiley'` scene and `'bin'` scene while preserving legacy scenes `'clawy'` and `'guardian'`.
  - `app/src/main/java/com/example/ui/mascot/MascotView.kt`: Added `MascotScene.SMILEY` and `MascotScene.BIN`, `fillLevel` bridge sync, `SLEEPY` lockout mapping, and orange-free `MascotStaticCanvasFallback`.
  - `app/src/main/java/com/example/ui/filemanager/CleanVectors.kt`: Switched Clean hero mascot to `MascotScene.BIN`.
- **Assumptions:** Pinned `three.module.min.js` (r160, 670,681 bytes) and strict offline CSP in `index.html` remain unmodified.

---

# Round 10 — Task Notes

## Task 1 — Mascot 3D Final Polish (`bin` & `smiley` State Machine)
- **Files changed:**
  - `app/src/main/assets/mascot3d/mascot.js`: Implemented deterministic fixed-seed Mulberry32 PRNG (`createDeterministicRng`), `ACTIVE (3–6s) -> REST (2–4s, 30% breathing amplitude, sway stopped)` rest cycle controller, generic `300–600ms easeInOutCubic` emotion/fill (`1.0s`) tween helper, pre-allocated color scratch objects (zero per-frame allocations in animation loop), breathing `sleepyMouth` + staggered floating/fading `Zzz` bubbles synced to `setLockoutSeconds`, damped `error_shake`, `unlocked` double-bounce, per-emotion blink cadence, `easeOutBack` bin tap overshoot, and decaying scan shake + parabolic paper fly-out.
  - `app/src/main/java/com/example/ui/mascot/MascotView.kt`: Added deterministic Kotlin motion/timing helpers (`MascotDeterministicRng`, `MascotEasing`, `MascotScalarTween`, `MascotRestCycleController`, `MascotZzzLifecycle`, `MascotBlinkPolicy`, `MascotMotionCurves`) and wired `lockoutSeconds` into `MascotView` and `MascotBridge.setLockoutSeconds(...)`.
  - `app/src/main/java/com/example/ui/filemanager/PrivateSafePinUi.kt`: Passed `lockoutSeconds` to `MascotView` and held `MascotMotionCurves.UNLOCK_HOLD_DURATION_MS` (`1,200ms`) on unlock/biometric success.
  - `app/src/test/java/com/example/ui/mascot/MascotLogicTest.kt`: Added JVM unit tests for deterministic rest cycles, easings, 1s fill tween, staggered Zzz bubble lifecycle, lockout-synced Zzz cadence, and blink policies.
- **Assumptions:** Pinned `three.module.min.js` (`SHA-256: 3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6`), CSP in `index.html`, and signing config remain untouched.

## Task 2 — 6-Category Grid View Revamp
- **Files changed:**
  - `app/src/main/java/com/example/data/filemanager/ArchiveExtractor.kt`: Added `countArchiveEntriesCached(file: File)` with bounded 256-entry LRU cache (`entryCountCache`) supporting `.zip`/`.cbz`/`.jar`/`.7z`/`.tar`/`.tar.gz`/`.tgz`/`.tar.xz`/`.gz`/`.xz` and caching `-1` sentinel for unsupported/unreadable archives.
  - `app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt`: Revamped `AlbumPhotosGridView` (`3`-column full-bleed `1.dp` gap, `4.dp` corners, no footer/chrome) and `VideosBrowserView` grid (`3`-column `12.dp` rounded tiles, centered play badge, gunmetal duration pill, `8.dp` gutters).
  - `app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt`: Added `DocTileKind` and `CategoryGridVisualLogic` (orange-free Cobalt/Emerald/Crimson/Slate tokens) and updated `MediaCategoryListView` grid mode for `AUDIO`, `DOCUMENTS`, `APKS`, and `ARCHIVES` (`2`-column `16.dp` horizontal padding, `8.dp` gutters, async archive entry counts via `produceState`) while preserving list view, sort, filters, selection, and empty states.
  - `app/src/test/java/com/example/ui/filemanager/FileManagerCategoryGridLogicTest.kt`: Added JVM unit tests covering orange-free doc classification/colors, APK/Archive formatters, and cached archive entry counting.
- **Assumptions:** `.rar` archives remain unsupported for entry counting (`null` returned, size shown without count suffix).

## Task 3 — Recent Section (`HomeSidebarDrawer` Tab 0 Only)
- **Files changed:**
  - `app/src/main/java/com/example/data/AppRepository.kt`: Removed the `historyLimit` trim block in `insertRecentFile()` so Opened History is unlimited in Room while preserving `SettingEntity.historyLimit` in the database schema for migration compatibility.
  - `app/src/main/java/com/example/data/filemanager/MediaStoreCategoryEngine.kt`: Added keyed listener registration (`registerListener`/`unregisterListener`) alongside `startObserving`/`stopObserving` so the drawer observes MediaStore live without overwriting `FileManagerWorkspace`.
  - `app/src/main/java/com/example/data/filemanager/RecentDeviceFilesHelper.kt`: Added `RecentDeviceFilesHelper` (timestamp normalization, Trash/hidden filtering, path deduplication, uncapped descending sort, `"Added ..."` formatting) and uncapped `RecentDeviceFilesPagingSource`.
  - `app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt`: Added `queryRecentDeviceFilesMerged()` and `pagedRecentDeviceFilesFlow(...)` merging `MediaStore.Files` (`DATE_MODIFIED`/`DATE_ADDED`) with common folders (`Downloads`, `Documents`, `File Claw`, `Bluetooth`, `imported`).
  - `app/src/main/java/com/example/ui/filemanager/FileManagerSession.kt`: Added `recentDeviceFilesCount` and `recentDeviceFilesRefreshTick`.
  - `app/src/main/java/com/example/ui/screens/HomeScreen.kt`: Updated `HomeSidebarDrawer` (`selectedDrawerTab == 0` only) with unlimited Opened History, `OPENED HISTORY` / `RECENT FILES` header pill toggle, Grid/List toggle, live Paging 3 `Recent Files` view, `"Files yahan dikhegi jab koi nayi file add hogi"` empty state, and 6-action overflow menu (`Open with`, `Share`, `Copy`, `Move`, `Delete -> Trash`, `Properties`). `FileManagerDashboard.kt` and the main `HomeScreen` `Scaffold` body remain untouched.
  - `app/src/test/java/com/example/ui/screens/RecentFilesDrawerLogicTest.kt`: Added JVM unit tests for unlimited `AppRepository.insertRecentFile`, header labels, `RecentDeviceFilesHelper` merge/dedupe/filtering/formatting, and multi-page `RecentDeviceFilesPagingSource` loading.
- **Assumptions:** `SettingEntity.historyLimit` remains in the Room schema to preserve existing migrations; UI enforcement in `HomeSidebarDrawer` was removed cleanly.

## What Remains / Kya Bacha Hai
- **On-device / streaming emulator visual & runtime verification** (no emulator/ADB available in this cloud build container):
  - Verify WebGL 3D `bin` and `smiley` rest/transition/sleepy/Zzz/unlock animations visually on a real GPU/WebView (`MascotView`).
  - Verify live `ContentObserver` auto-refresh in `HomeSidebarDrawer` `RECENT FILES` mode when external apps download/create files on device storage.
  - Verify `6`-category grid thumbnails, APK icons, and archive entry counts visually in light & dark themes on a real device/emulator.
- **Git metadata:** The workspace checkout contains no `.git` directory (`git status` unavailable locally), so exact commit/branch metadata should be verified from your upstream Git environment before tagging/pushing.
