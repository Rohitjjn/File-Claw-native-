# QA Report — File Claw Native Restoration Pass

## Scope & Mode
Applied `creative-product-studio` (cloned from `Rohitjjn/agent-skills`) in **RESTORATION** mode across File Claw Native (`versionName = "1.5.0"`, `applicationId = "com.aistudio.filesclaw.apxqzy"`). No brand redesign, no new dependencies, no architecture rewrite, and no modification to do-not-touch boundaries (`three.module.min.js`, signing configs, Media3 `1.3.1`, Private Safe crypto, `TrashVaultPolicy`, Room schema, manifest permissions).

## Summary Counts
- **Findings logged**: 9 (`F-001`..`F-009`)
- **Fixed cleanly**: **1** full (`F-004`: 10 `printStackTrace()` + 1 silent backup `catch`) and **2** partial (`F-002`: **13** of 49 small `IconButton` touch targets restored; `F-005`: **1** `!!` removed in `VideoQueueRepository.kt:191`)
- **Gated behind Decision Cards**: **4** (`Q-001` palette/AA contrast, `Q-002` `xspreadsheet` missing SVG, `Q-003` `strings.xml` i18n scope, `Q-004` Play storage permissions), plus `Q-005` (no `.git` directory)
- **Quarantined**: 36 dense/crowded `IconButton`s (`SearchScreen.kt:180` inside `44.dp` pill + 35 others), 27 guarded Kotlin `!!` sites, `F-001`, `F-003`, `F-006`, `F-007`
- **False positives cleared**: 6 categories (8 legitimate `onClick = {}`, 3 compliant `PlayerSheetsAndModals` buttons, 2 decorative `Image`s, 3 JS `!!(expr)`, 1 UI sample `println`, offline WebView `allowFileAccess = false`)

## Files Modified (Production Code Only — Minimal Diff)
1. `app/src/main/java/com/example/MainActivity.kt` — 3 `e.printStackTrace()` → `Log.w("MainActivity", ...)`
2. `app/src/main/java/com/example/viewmodel/MainViewModel.kt` — 5 `e.printStackTrace()` → `Log.w("MainViewModel", ...)`; silent backup `catch (_: Exception) {}` at line 1540 → `Log.w`
3. `app/src/main/java/com/example/ui/preview/viewers/MediaAndBinaryPreviews.kt` — 2 `printStackTrace()` → `Log.w("MediaAndBinaryPreviews", ...)`
4. `app/src/main/java/com/example/core/video/VideoQueueRepository.kt` — explicit `cached != null && !VideoProbeCachePolicy.shouldProbe(cached, mtime)` eliminating `cached!!.durationMs`
5. `app/src/main/java/com/example/ui/preview/chrome/PreviewFindBar.kt` — removed `.size(32.dp)`/`.size(36.dp)` on 3 `IconButton`s (parent row is `64.dp` tall)
6. `app/src/main/java/com/example/ui/component/AppearanceBottomSheet.kt` — removed `.size(32.dp)` on close `IconButton`
7. `app/src/main/java/com/example/ui/component/DocumentOutlineBottomSheet.kt` — removed `.size(32.dp)` on clear `IconButton` and changed enclosing filter `Surface` from `.height(44.dp)` to `.heightIn(min = 48.dp)`
8. `app/src/main/java/com/example/ui/component/FilePropertiesBottomSheet.kt` — removed `.size(40.dp)`/`.size(36.dp)` on 2 copy `IconButton`s
9. `app/src/main/java/com/example/ui/screens/HomeScreen.kt` — removed `.size(40.dp)` on header Search & Import `IconButton`s
10. `app/src/main/java/com/example/ui/screens/SearchScreen.kt` — removed `.size(40.dp)` on back `IconButton`
11. `app/src/main/java/com/example/ui/screens/AllFilesScreen.kt` — removed `.size(40.dp)` on batch-delete & close-search `IconButton`s
12. `app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt` — removed `.size(40.dp)` on storage breakdown close `IconButton`

## Verification Evidence
- `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` → **`BUILD SUCCESSFUL in 1m 47s`** `[VERIFIED]`
  - JUnit: **`suites=117 tests=671 failures=0 errors=0 skipped=0`** `[VERIFIED: XML reports]`
  - APK: `app/build/outputs/apk/debug/app-debug.apk` (**57M**, `versionName = "1.5.0"`, `versionCode = 29970212`) `[VERIFIED: output-metadata.json]`
- `node --test tools/docx-tests/*.test.cjs` → **`164/164 pass, 0 fail`** `[VERIFIED]`
- `sha256sum app/src/main/assets/mascot3d/three.module.min.js` → **`3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6`** (exact match) `[VERIFIED]`
- `check_assets.py scan app/src/main/assets` → `18 files read, 1 problem` (`xspreadsheet.css:851`, gated by `Q-002`) `[VERIFIED]`
- `contrast_check.py pair` → `4/14 FAIL` (all 4 legacy `ClaudeTerracotta`/`ClaudeOrangeAccent`/`ClaudeSoftTomato` pairs, gated by `Q-001`) `[VERIFIED]`
- Static sweeps post-fix: `printStackTrace` **`0`** (was 10), empty `catch` **`2`** (was 3), `IconButton(< 48.dp)` **`36`** (was 49), `!!` **`30`** (was 31), `TODO/FIXME/HACK/XXX` **`0`**, `@Ignore/@Disabled` **`0`** `[VERIFIED]`

## Honest Gaps (`[UNVERIFIED]`)
- **No emulator / device / `adb`**: rendered pixel spacing (especially `PreviewFindBar` horizontal width at `360dp`), TalkBack focus traversal, gesture feel, Media3 hardware codec fallback, MediaStore sorting on Android 11–14, WebGL mascot rendering, and editable CSV toolbar rendering are all `[UNVERIFIED: requires on-device/emulator testing]`.
- **Combined `lintDebug` + `jacocoCoreVerify`**: timed out (`HTTP 504` after 5 min) and was **not** marked passed. `[UNVERIFIED]`
- **No `.git` repository**: no commits, branches, or PRs exist or were created. `[VERIFIED: git status]`
- **No Playwright / Lighthouse / axe-core / `rg` / `semgrep`**: substituted with native static checks and `contrast_check.py` / `check_assets.py`.

## Ledger Location
All artifacts live in `/docs/polish/`:
`skills-inventory.md`, `capabilities.md`, `do-not-touch.md`, `ratchets.md`, `feature-matrix.md`, `findings.md`, `ui-audit.md`, `quarantine.md`, `questions.md`, `assumptions.md`, `decision-log.md`, `parking-lot.md`, `progress.md`, `qa-report.md`.
