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

---

# Round 11 — Task Notes (Recent Screen Rework, Category Defaults, Preview & Search Upgrades)

## Package A — Recent Drawer Screen (`HomeScreen.kt`, `RecentFileDao.kt`, `AppRepository.kt`, `RecentDeviceFilesHelper.kt`, `FileManagerRepository.kt`)
- **Files changed:**
  - `app/src/main/java/com/example/ui/screens/HomeScreen.kt`: Removed Grid/List toggle and grid branches from Recent drawer tab (list-only); removed total-count chip (`"N files"`) from Recent header; replaced right-side mode toggle with a `44.dp × 24.dp` animated `Role.Switch` (`drawer_recent_mode_toggle`) switching Opened History ↔ Recent Files; grouped Recent Files by day (`Today`, `Yesterday`, `N days ago`) skipping empty days; switched Opened History selection cards to uniform `1.dp` border + Cobalt tint (`primary.copy(alpha = 0.14f)`), whole-card tap toggle, leading check icon, and hidden trailing menu while selecting; hid Settings footer divider + row during drawer selection mode; replaced Hinglish empty-state string with English copy.
  - `app/src/main/java/com/example/data/RecentFileDao.kt` & `app/src/main/java/com/example/data/AppRepository.kt`: Added `deleteOlderThan(cutoffMs)` and `purgeExpiredHistory()` (7-day retention) invoked on `MainViewModel` startup and before `insertRecentFile()` without modifying Room schema `version = 5`.
  - `app/src/main/java/com/example/ui/filemanager/FileManagerModels.kt`, `app/src/main/java/com/example/data/filemanager/RecentDeviceFilesHelper.kt`, `app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt`: Added `MediaEntry.dateAdded`, 7-day retention filtering (`RECENT_RETENTION_DAYS = 7`), DST-safe `dayGroupLabel()`, and `groupRecentFilesByDay()`.

## Package B & E — Category Defaults, Video Thumbnail Smoothness & Photo Albums 2-Column Grid
- **Files changed:**
  - `app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt`: Verified `resolveCategorySortOption(null)` defaults all 6 categories to `FileSortOption.DATE_DESC` (newest first) while folder browsing keeps `NAME_ASC`; updated `loadVideoThumbnail()` with `.size(256, 256)` and explicit `memoryCacheKey` + `diskCacheKey`.
  - `app/src/main/java/com/example/ui/component/MediaThumbnailOrIcon.kt`: Bounded thumbnail decoding (`size(256, 256)`), explicit Coil `memoryCacheKey`/`diskCacheKey`, `ColorDrawable` neutral placeholder, `.crossfade(120)`, and `Color(0xFF1E293B)` video slot.
  - `app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt`: Updated `VideosBrowserView` thumbnails to `256×256` keyed Coil requests and redesigned `PhotoAlbumsView` 2-column grid with `1.05f` cover ratio, `16.dp` rounded corners, `10.dp` gutters, explicit album cover cache keys, and crisp folder typography.

## Package C — Default System Theme
- **Files changed:**
  - `app/src/main/java/com/example/data/SettingEntity.kt` & `app/src/main/java/com/example/ui/theme/Theme.kt`: Changed default theme from `"Light"` to `"System"` for fresh installs while preserving existing persisted user preferences.

## Package D — Zip Preview Visual Revamp & Safe Entry Actions
- **Files changed:**
  - `app/src/main/java/com/example/core/archive/ArchiveActionHelper.kt`: Added pure helpers for `.apk` entry detection, safe extraction parent resolution (`PathGuard.isInside` check for app-internal directories), traversal-safe unique destination naming, and cache staging paths (`zip_extracts`).
  - `app/src/main/java/com/example/utils/ApkInstallHelper.kt`: Shared `FileProvider` + `ACTION_VIEW` (`application/vnd.android.package-archive`) installer helper.
  - `app/src/main/java/com/example/viewmodel/MainViewModel.kt`, `app/src/main/java/com/example/ui/preview/viewers/ArchiveAndImagePreviews.kt`, `PreviewContent.kt`, `PreviewScreenSurface.kt`, `FileManagerWorkspace.kt`: Redesigned `ZipPreview` with clean Material 3 neutral surfaces and Cobalt accents, added `"Extract all"`, inline expandable folders, flat searchable entry list, per-entry `"Extract"` (`Icons.Outlined.Download`), `archivePassword` forwarding, and safe APK-in-ZIP staging + Android install prompt without switching preview state to Hex/Binary.

## Package F — File Properties Sheet Overhaul
- **Files changed:**
  - `app/src/main/java/com/example/ui/component/FilePropertiesMetadataHelper.kt` & `app/src/main/java/com/example/ui/component/FilePropertiesBottomSheet.kt`: Built scrollable grouped sections (`General`, `Media`/`Package`, `Location`, `Integrity`) with exact byte sizes, size on disk (`StatFs`), created/modified timestamps, image/audio/video/APK metadata (`MediaMetadataRetriever`, `MediaExtractor`, `PackageManager`), long-press-to-copy rows, and async on-demand `"Compute MD5 & SHA-256"` hashing.

## Package G — Search One-Time Index & Clear-History Confirmation
- **Files changed:**
  - `app/src/main/java/com/example/core/search/StorageSearchIndex.kt`, `app/src/main/java/com/example/viewmodel/MainViewModel.kt`, `app/src/main/java/com/example/ui/screens/SearchScreen.kt`: Replaced per-keystroke disk scanning with one-time `StorageSearchIndex` (`seedFromCache` + single `ensureStorageIndexBuiltOnce()` + incremental updates on add/move/delete + multi-token ranking + `200ms` debounce), removed `"Building index..."` flicker while typing, removed `ClaudeOrangeAccent` usage in `SearchScreen.kt`, and added an `AlertDialog` confirmation before `"Clear all"` recent searches.

## Package H — WhatsApp Quick Destination Brand Icon
- **Files changed:**
  - `app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt`: Added vector-drawn `WhatsAppLogoGlyph` (`#25D366` green circle + white speech bubble + phone handset) used strictly for `fm_pill_whatsapp`. Zero other edits in `FileManagerDashboard.kt`.

## Verification Summary (Round 11)
- `./gradlew testDebugUnitTest assembleDebug --console=plain`: **PASSED** (`410` tests run, `0` failures, `0` errors, `0` skipped — including `7` tests in `RecentFilesDrawerLogicTest` and `5` tests in `Round11FeaturesTest`).
- `sha256sum app/src/main/assets/mascot3d/three.module.min.js`: `3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6` (unchanged).
- Repo hygiene: `.gradle/` in `.gitignore`, no `public/` folder at repo root, no orange hex values added in Round 11 files (`#25D366` used solely in `WhatsAppLogoGlyph`).

## What Is Still Left
- **On-device / streaming emulator verification** (no emulator or ADB available in this container):
  - Confirm `"System"` theme follows OS Light/Dark mode on a clean install.
  - Confirm Recent Files day headers (`Today`, `Yesterday`, `N days ago`) and 7-day purge against real `MediaStore` rows + Room history.
  - Confirm smooth video thumbnail scrolling (`VideosBrowserView` / drawer) and 2-column `PhotoAlbumsView` visual spacing.
  - Confirm tapping an `.apk` inside `ZipPreview` stages and launches the Android package installer confirmation dialog, and `"Extract"` / `"Extract all"` write to the expected folder.
  - Confirm File Properties sheet long-press-to-copy toast/clipboard behavior and async MD5/SHA-256 digest calculation on device files.
  - Confirm Search drawer/screen responsiveness during fast typing without index rebuild flicker, and visual appearance of the `#25D366` WhatsApp quick pill.
