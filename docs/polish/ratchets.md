# Quality Ratchets — Baseline vs Post-Fix

Metrics verified on disk after surgical restoration fixes.

| Metric | Baseline (Pre-fix) | Target | Post-fix | Delta | Evidence |
|---|---:|---:|---:|---|---|
| Main Kotlin files (`app/src/main/java`) | 246 (`89,120` lines) | No bloat | 246 | 0 | `[VERIFIED: find + wc -l]` |
| Test Kotlin files (`app/src/test/java`) | 117 | ≥ 117 | 117 | 0 | `[VERIFIED: find]` |
| JVM unit tests passing | 671 / 671 | 671+ / 0 fail | **671 / 671** (`suites=117, fail=0, err=0, skip=0`) | PASS | `[VERIFIED: ./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain]` |
| Debug APK | `versionName = "1.5.0"` | Builds cleanly | **57M** (`versionName = "1.5.0"`, `versionCode = 29970212`) | PASS | `[VERIFIED: output-metadata.json]` |
| Node DOCX contract tests passing | 164 / 164 | 164+ / 0 fail | **164 / 164** (0 fail) | PASS | `[VERIFIED: node --test tools/docx-tests/*.test.cjs]` |
| `@Ignore` / `@Disabled` tests | 0 | 0 | **0** | 0 | `[VERIFIED: grep]` |
| `TODO` / `FIXME` / `HACK` / `XXX` markers | 0 | 0 | **0** | 0 | `[VERIFIED: grep]` |
| Empty `catch (_: Exception) {}` blocks | 3 | ≤ 2 | **2** (`TextWindowReader.kt:139`, `Ole2CompoundFile.kt:312` `close()` blocks) | **−1** (`MainViewModel.kt:1540` now logs `Log.w`) | `[VERIFIED: grep]` |
| `e.printStackTrace()` / `ex.printStackTrace()` | 10 | 0 | **0** | **−10** | `[VERIFIED: grep]` |
| `println(` in `app/src/main/java/` | 1 (harmless UI sample string) | 1 | **1** (`AppearanceBottomSheet.kt:523`) | 0 | `[VERIFIED: grep]` |
| Empty `onClick = {}` (dead controls) | 0 dead (8 legitimate) | 0 dead | **0 dead** | 0 | `[VERIFIED: manual view_file]` |
| `Image(contentDescription = null)` non-decorative | 0 non-decorative (2 decorative) | 0 | **0** | 0 | `[VERIFIED: view_file]` |
| `IconButton(...)` with `.size/.width/.height(< 48.dp)` on own modifier | **49** | Lower (safe subset fixed) | **36** (35 quarantined + `SearchScreen.kt:180` inside `44.dp` pill) | **−13** | `[VERIFIED: Python paren-balanced parser]` |
| Force unwraps (`!!`) in `app/src/main/java/` | **31** (28 Kotlin + 3 JS `!!(expr)`) | Lower (safe subset) | **30** (27 Kotlin + 3 JS `!!(expr)`) | **−1** (`VideoQueueRepository.kt:191`) | `[VERIFIED: grep]` |
| Raw `Color(0x...)` literals in `ui/` | 440 | Do not increase | **440** | 0 | `[VERIFIED: grep -roh]` |
| `strings.xml` entries | 1 (`app_name = 'Files Claw'`) | Gated (`Q-003`) | **1** | 0 | `[VERIFIED: grep]` |
| Broken local asset references | 1 (`xspreadsheet.css:851`) | 0 (after `Q-002`) | **1** (gated by `Q-002`) | 0 | `[VERIFIED: check_assets.py]` |
| WCAG 2.2 AA contrast failures (tested theme pairs) | 4 / 14 FAIL | 0 / 14 (after `Q-001`) | **4 / 14 FAIL** (gated by `Q-001`) | 0 | `[VERIFIED: contrast_check.py pair]` |
| `three.module.min.js` SHA-256 | `3e690ac7...f69ba6` | Exact match | `3e690ac7d180b0aadf0891bea39eec643e29e2d3e75c99b18689518665f69ba6` | EXACT | `[VERIFIED: sha256sum]` |
| Combined `lintDebug` + `jacocoCoreVerify` | Timed out (504) | Run separately in CI | **UNVERIFIED** | — | `[UNVERIFIED: HTTP 504 timeout after 5 min]` |
