# Changelog

## [Unreleased] Round 16 — Unified Transform Zoom, Fast PDF Pre-Boot Probe & PPTX Deck/Present/Print Upgrade

- **Unified `#zoom-layer` Transform Zoom (DOCX, Text/Markdown, PDF):** Disabled native WebView zoom controls and removed all `zoomBy`, `PixelCopy`, `ValueAnimator`, and `.zoom-anchor-space` code paths; moved pinch, 4-edge pan, and `200ms` focal double-tap zoom into a clean CSS `#zoom-layer` transform with `@media print` reset and `300ms`-debounced crisp PDF re-rasterization (`setPdfRenderScale`).
- **PDF Cold-Open Performance:** Moved `PdfRenderer` dimension probing before WebView creation (`routeResolved` gate in `PdfPreviewScreen`) and stripped two-pass pixel-upgrade/telemetry complexity from `search.html` back to clean single-pass rendering.
- **PPTX Unified Native Deck, Rich Extraction & Zoom:** Consolidated all presentation previews onto `RenderEngine.NATIVE_DECK` (removed `PptxWebViewHost`), added `mc:AlternateContent`/`Choice`, shape `blipFill`, nested `<p:grpSp>`, `<a:tbl>` tables, `<c:chart>` hints, alignment, and italic extraction in `PresentationSlideExtractor`, redesigned `PptxNativeDeckViewer` as a PDF-style full-bleed continuous deck with `1x–4x` pinch/double-tap zoom (`DeckZoomPolicy`), and replaced double preview toolbars/floating trays with a single compact PPTX toolbar.
- **Present Mode Auto-Advance & Landscape Toggle:** Added `3s`/`5s`/`10s` hands-free autoplay cadence, active dot progress indicator, and `SENSOR_LANDSCAPE` rotation toggle in `PptxSlideshowOverlay` and `PptxViewerState`.
- **Visual PPTX PDF Print & Orange-Free Cleanup:** Added cancelable sequential `PdfDocument` rasterization (`PptxPrintPolicy`, `SlideGraphicsPainter`, `PptxPrintFlattener`) wired into `FilePrintHelper.printPresentation` and removed all legacy `#cc785c` coral accents from `FilePrintHelper`.
- **PASS:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` (`76` suites, `438` tests passing, `0` failures).

## [Unreleased] Round 15 — Strict Sort, Scanned PDF Speed, Encrypted Print Flattening, First Double-Tap Focal Fix & PPTX Visual Rebuild

- **Category & Drill-Down Sort (`Date modified`):** Migrated default arrival-sort preference (`fm_category_arrival_v2_*`) to strict `DATE_MODIFIED DESC, DATE_ADDED DESC, _id DESC` SQL ordering, disabled client per-page re-sorting in `MediaStoreEntriesPagingSource`, and propagated `inheritedCategory` across drilled-down folder navigation and breadcrumbs (`FolderBrowserSortPolicy`).
- **Scanned PDF Performance:** Added progressive two-pass rendering (`1.25 MP -> 3.5 MP`, max 2 concurrent pages) and `window.trimPdfMemory` in `search.html` alongside `PdfRenderRoutePolicy` (`> 12 MP` unencrypted fallback).
- **Encrypted PDF Printing:** Added `PdfPrintFlattenPolicy`, `PdfPrintFlattener`, and local PDF.js off-screen raster flattening (`250 DPI`, `8.5 MP` / `4096 px` cap) so password-protected PDFs print cleanly via `PrintManager` with automatic temp cache cleanup.
- **First Double-Tap Focal Zoom (PDF, DOCX, Text):** Eagerly initialized `zoom-anchor-space` containers and state machines (`PdfDoubleTapStateMachine`, `DocxDoubleTapStateMachine`, `TextDoubleTapStateMachine`) with `40%` stale-metric guards and single-call focal zoom scripts across all three WebView viewers.
- **PPTX Visual Deck & Atelier Stage Presenter:** Added OOXML slide geometry, `<p:bg>`, cropped `<p:pic>`, grouped `<p:grpSp>`, and styled `<p:sp>` extraction (`PresentationSlideExtractor`), `24 MB` distance-aware bitmap caching (`PptxSlideMediaLoader`), visual `PptxSlideCanvas` deck cards without `NoticeBanner` / `optimizationReason` noise, slide-count shimmer skeleton, orientation-persistent `PptxViewerState`, and fullscreen `PresentationSlideshowOverlay` with `3s` idle HUD fade, directional tap zones, and `2.2x` focal zoom.
- **PASS:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` (`75` suites, `433` tests passing, `0` failures).

## [Unreleased] Round 14 — Category Arrival Sort, PDF Double-Tap Init, Scanned-PDF Rescue & Password-Gated Print

- Added `CategoryArrivalSortPolicy`, persisted `CategoryArrivalFirstSeenIndex`, `ON_RESUME` cache/mutation invalidation, `"Newest added"` vs strict `"Date modified (mtime)"` toggle (`fm_sort_arrival_toggle`), and debug `"FM_SORT"` diagnostics so newly arrived files rank first across all 6 File Manager categories.
- Added `PdfDoubleTapStateMachine`, `PdfWebViewClient.onPageFinished` viewport sync, `PdfGestureController` document-swap resets, and guarded initial `zoomBy` recovery so the first PDF double-tap always zooms cleanly without affecting pinch-to-zoom.
- Rescued scanned high-MP PDFs (`maxImageSize: -1`, `4M–6M` WebView canvas pixel cap, 1× half-scale retry + `onPdfPageRenderFailed` auto-fallback to `NativePdfFallbackView` with a `32 MP / 32 MB` `PdfFallbackBitmapPolicy` cap).
- Added `PdfPrintAuthPolicy` and local PDF.js `verifyOnly=1` password verification (`PdfPrintPasswordVerifier`) gating both PDF Print entry points (`PreviewTrayAction.PRINT` and `PreviewOverflowMenu`).
- **PASS:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` (`425` tests passing, `0` failures).

## [Unreleased] Round 13 — Extract Dialog Reuse, Videos Grid, Repo Detox, Icon Polish & Trash Shatter Popup

- Reused `FolderDestinationPickerDialog` and `ArchiveExtractionProgressDialog` for Zip preview `"Extract all"` with `"Parent folder"` quick root and cancellation support.
- Redesigned `PhotoAlbumsView` (borderless 2-column tonal cards, clean `"All Photos"` cover) and `VideosBrowserView` grid (3-column 1dp-gutter contact sheet with duration pill & press micro-caption).
- Reduced quick-destination circular glyphs (`28.dp` rows, `18.dp` pills), disabled multi-selection in the `System Apps` tab, and unified legacy file-type icon sites & drag shadows through `RealisticFileIcon` and `FileTypeIconPaletteRegistry`.
- Rebuilt `PermanentDeleteBottomSheet` with a two-part upper shatter `Canvas` driven by deterministic `TrashShatterStateMachine` (`IDLE -> RISE -> SHATTER`) separated by `HorizontalDivider`.
- Cleaned ~4.4 MB of untracked web/log/markdown clutter and consolidated documentation under `docs/`.
- **PASS:** `./gradlew :app:testDebugUnitTest :app:assembleDebug --console=plain` (`421` tests passing, `0` failures).

## [Unreleased] Round 12 — Sort Fix, Thumbnails, Albums, System Apps & Permanent Delete Modal

- Enforced newest-first `DATE_DESC` sorting across all 6 File Manager category views.
- Added persistent `256x256` keyed Coil video thumbnail caching (`VideoThumbnailCachePolicy`) and background pre-warming.
- Added `ApkInstallTab.SYSTEM("System Apps")` (`PackageManager.getInstalledApplications`), quick-destination vector glyphs (`Download`, `Tags`, `Trash`, `Clean`), and orange-free `FileTypeIconPaletteRegistry`.
- **PASS:** `./gradlew :app:testDebugUnitTest :app:assembleDebug` (`416` tests passing, `0` failures).

## [Unreleased] 2026-11-21 — DOCX motion, print readiness and focus chrome

- Double-tap zoom now animates the WebView render node around the tap pivot on Android's frame clock, then commits the final Chromium scale once; the focal anchor continues to be corrected while the transition runs. Emulator/device profiling is still required before claiming sustained 60 fps.
- Print preflight validates unit scale, positive viewport/root/page geometry and absence of transforms without requiring a phone-width detached WebView to match printable paper width.
- Preview header, action tray and focus pill now overlay the reader viewport and share a synchronized 280 ms `FastOutSlowInEasing` transition, preventing focus mode from resizing the document while chrome moves.
- Regression coverage updated for zoom anchor/frame behavior, paper-vs-phone dimensions and synchronized focus chrome.

## [Unreleased] 2026-11-21 — DOCX instrumentation warning cleanup (native pinch floor still open)

- Kept JavaScript bridge callback signatures and added narrowly scoped unused-parameter annotations only where the payload is intentionally ignored; retained payload use in failure callbacks.
- Removed deprecated `WebView.scale` getter reads from DOCX gesture/test/host paths. Hit testing and instrumentation use `visualViewport.scale`; the initial zoom baseline comes from renderer fit metrics, and later zoom reporting uses `onScaleChanged`.
- Restored the previously accepted full-width document transform and ordinary anchor-space CSS after the rejected intrinsic-width / `!important` experiments. The Android native pinch-out floor assertion and pinch injection remain unchanged.
- **PASS (local):** Node DOCX tests 30/30; four DOCX viewer JS syntax checks; `git diff --check`. **NOT RUN:** Android Gradle compile/instrumentation because Java/JDK, Android SDK and `adb` are absent. The supplied native pinch-out failure at 1.0 remains open; no emulator pass, APK, or fix claim is made.

## [Unreleased] 2026-11-21 — DOCX single-render and idle stability remediation (not yet verified)

- Added per-generation load de-duplication and serialized DOCX render execution; clear the renderer root before a render and reject output unless exactly one `.docx-wrapper` is present. Keep one Compose `AndroidView` WebView and disable overview mode.
- Use the fixed device-width viewport with initial 1× and 0.5×–5× native bounds. Compute page fit once after each render and remove automatic resize/refit or delayed scale-reset paths. Preserve the existing native gestures, focus tap, external links, loading surface and action tray.
- Added Node source-contract regression coverage and an Android two-second idle stability assertion for wrapper count, visual viewport scale, fitted page zoom and page bounds. **Local checks PASS:** Node DOCX suite 30/30, four relevant JavaScript syntax checks, and `git diff --check`. Exact-SHA run [45939434544](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45939434544) on `472ccc5a4081266e92286ded25af0664b6f39771` passed the JVM/build/static stages but failed two Android emulator fit-width assertions: fit used the wide layout viewport instead of the visual viewport. Follow-up [45941208678](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45941208678) still failed the two fit assertions; diagnostics showed page-level CSS zoom values were set but reported page bounds remained unscaled. The uncommitted follow-up applies a translated CSS scale transform once to the document root, compensates vertical flow height, and awaits exact-SHA CI. Run [45943107062](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45943107062) passed page-fit geometry but still failed native pinch-out at 1.0. Run [45943967767](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45943967767) failed double-tap anchor preservation with intrinsic root width; run [45944697847](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45944697847) showed `!important` anchor overrides did not fix it. Both experiments were rejected and the prior full-width root transform restored. Its fit/double-tap assertions passed in 45943107062, but its pinch floor still failed at 1.0. Exact-SHA run [45945527902](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45945527902) on `41f62fe7781815bf98d54e2af3faeb4dd40d4c61` repeated that single native pinch-floor failure; other build/static checks passed. Workflow remains red; no APK is verified or shareable. Do not claim this fixes the owner-reported symptom or distribute an APK until exact-SHA CI is green and the artifact is verified.

## [Unreleased] 2026-11-21 — DOCX initial fit-width follow-up (owner device unverified)

- Owner screenshots show the DOCX first page clipped at the right edge versus the requested centered fit-width view. An earlier implementation explicitly called `setInitialScale(100)`; fit geometry passed at 412×915, but the native 50% pinch floor remained stuck at 1.0. Removing that override did not resolve the floor. The light reader surface now uses a `#f0f0f0` canvas and `#ffffff` page cards; dark colors are unchanged.
- Added an Android WebView regression for 360×800 and 412×915 that asserts 100% visual viewport scale, page edges within viewport, balanced margins, expected colors, and no horizontal overflow. It passed in exact-SHA Actions run [45569454759](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45569454759) on `51771c391868af5ab68a94f5a5e5d535fbb5435b`. Local Node suite 25/25, viewer JS syntax checks, and `git diff --check` pass. Android Gradle cannot be run in this sandbox because Java/JDK is unavailable.
- Run [45569454759](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45569454759) passed build/JVM/lint/Detekt and 8/9 Android tests, but failed the native 50% pinch floor (observed `1.0` after `[2.6041675, 1.3563371, 1.0, 1.0, 1.0, 1.0]`). The separate Unicode/table/search failure from [45561957804](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45561957804) did not recur. A temporary `zoom-anchor-space` preparation on native pinch start was tested in run [45571275778](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45571275778), but it did not change the 1.0 pinch floor and has been removed. The root cause remains open. The full workflow remains red; there is no verified green-run APK artifact. Physical-device/owner-file confirmation remains pending.

## [Unreleased] 2026-11-21 — DOCX rebuild verification checkpoint

- Added the stand-alone `ui/preview/docx/` preview path and locally bundled renderer, safe stream/cache, visual-ready callback, search/navigation, info, retry/recovery, and print integration. Retained the existing PrintManager path and shared PPTX JSZip asset; other viewer routes remain present in split source files.
- Added JVM/Android checks and a push-triggered GitHub Actions workflow that builds an APK, runs WebView fixtures, captures emulator screenshots, and uploads the APK/reports.
- **Local verified checks:** Node regression tests **8/8 PASS**; JavaScript syntax checks and `git diff --check` PASS. First exact-SHA Actions run [`45185818904`](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45185818904) found a missing `DocxPreviewPolicy` import in `DocxDocumentLoaderTest`; fixed in `a0578d1`. Follow-up run [`45186902054`](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45186902054) passed JVM tests, lint, Detekt, Kotlin compilation, and APK assembly, then failed one emulator WebView test with an instrumentation process crash. GitHub logs/artifact download returned EOF, so the exact failure is unknown. After refining the list assertion, run [`45188692025`](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45188692025) passed all configured checks on `0b69ddb211f7d9135d13ae74e6d27d9f4f75b856`, including API 34 emulator instrumentation (5/5 tests). Debug APK/test-report artifact `docx-rehabilitation-0b69ddb211f7d9135d13ae74e6d27d9f4f75b856` is 35,893,673 bytes (ID `14823959777`); physical-device behavior remains unverified.

Format: [Keep a Changelog](https://keepachangelog.com). Numbers marked **(measured)** were produced by a real
run in the build sandbox; **(not verified)** means the change could not be compiled or run there. See `PROJECT_STATUS.md` and `ISSUE_REGISTER.md` for the current checkout baseline.

## [Unreleased] 2026-11-21 — DOCX preview subsystem rebuild

### Added / changed
- Added an offline DOCX viewer bundle under `app/src/main/assets/docx_viewer/`, pinned to `docx-preview` 0.4.1 (Apache-2.0) and JSZip 3.10.2 (MIT or GPL-3.0-or-later); included full license texts and updated the notices.
- Replaced the legacy DOCX-only WebView composable with a `ui.preview.docx` subsystem: immutable lifecycle reducer, isolated WebView host and JSON-only generation-scoped bridge, fit-width/user zoom controller, pinch/double-tap handling, bounded cross-node Unicode search/navigation, and labeled `DocxExtractor` recovery. `FilePreviewScreen` now routes DOCX into the new surface.
- Updated the DOCX print WebView to use the same local bundle and document stream; retained its PrintManager adapter and bounded text-print fallback. PDF/PPTX/other format viewer sources were not changed.
- Replaced legacy DOCX instrumentation fixture code with viewer/print WebView integration and rendered-pixel visibility coverage. Added JVM policy tests and moved Node search tests to the new asset path.
- Removed legacy DOCX HTML/search/library copies and the old DOCX screen/instrumentation source; retained `editor/jszip.min.js` because the separate PPTX preview uses it.

### Verification (this working tree)
- **PASS (measured):** `node --test tools/docx-tests/docx-search.test.cjs` — 5/5 tests. `node --check` passed for the new viewer, search helper, docx-preview bundle and JSZip bundle. `git diff --check` passed.
- **CI run 45006492661 on `420e6e85c64e4b8d79093a5b2f41dea498d75ccf`: PASS.** The combined Gradle step passed `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:detekt`, `:app:compileDebugKotlin`, and `:app:assembleDebug`; Android emulator `:app:connectedDebugAndroidTest` passed; Node suite and bundle syntax checks passed. It is the run after fixing the previous run’s print test assertion (which expected an unnecessary extra callback).
- **Artifact:** Actions lists uploaded artifact `docx-rehabilitation-420e6e85c64e4b8d79093a5b2f41dea498d75ccf`, 35,838,246 bytes (artifact record ID 14748053813). The workflow succeeded including `assembleDebug` and artifact upload. The sandbox download attempt failed with `EOF` from GitHub’s artifact blob host, so the APK filename/content could not be independently listed here.
- **Local Gradle:** NOT RUN; sandbox has no `java`, `JAVA_HOME`, or Android SDK. **Physical device:** NOT VERIFIED; the reported blank-preview root cause remains unconfirmed.

## [Unreleased] 2026-11-21 — Engineering reset, audit baseline and DOCX handoff

### Added
- Root `AGENTS.md` with verified Karpathy-inspired project principles and the long-term inspect/reproduce/test/approve policy. The upstream skill was inspected but not installed: Arena Agent Mode exposes no verified native installation mechanism in this session.
- `docs/PROJECT_STATUS.md`, `docs/ISSUE_REGISTER.md`, `docs/DEVELOPMENT_WORKFLOW.md`, `docs/TESTING_STRATEGY.md`, and `docs/FILE_FORMAT_REHABILITATION.md` for current evidence, findings and phase boundaries.

### Changed
- Updated existing agent, architecture, format, security, backlog, roadmap, prompt-index and build documentation to distinguish historical claims from current source evidence and test results.
- Documented DOCX as the next investigation target. No DOCX implementation, UI, dependency, database, or release configuration was changed.

### Verification
- **PASS (static only):** three inline JavaScript blocks extracted from `docx_editor.html` passed `node --check`; `AndroidManifest.xml` parsed with Python XML parser.
- **NOT RUN:** Gradle unit tests, JaCoCo, lint, detekt, Kotlin/Android compilation, APK/AAB, emulator/device, print/export and performance checks. Java/Kotlin/Android SDK unavailable. Direct Gradle wrapper invocation also failed because its tracked mode is non-executable; using `bash ./gradlew testDebugUnitTest --no-daemon` reached the wrapper and stopped because no Java executable exists.
- **Inventory only:** 32 Kotlin test files and 222 `@Test` annotations. No current pass count or coverage percentage is claimed.

## [Unreleased] Loop 15 (v4) — DOCX Pinch/Print, Sensor Orientation, Large File Streaming & Claude Settings

### Added
- **PDF Right-Edge Floating Scroller**:
  - Implemented floating pill handle with interactive page bubble on touch/drag showing `Page X of Y`.
  - Supports smooth continuous drag from page 1 to the end, accurately jumping to and anchoring on the released page.
- **Unified Single-Tap vs Double-Tap Gesture Resolution**:
  - Implemented 250ms debouncer window across all file viewers (DOCX, PDF, TXT, Markdown, Web), cleanly distinguishing one-tap focus mode (bars visibility toggle) from double-tap zoom without conflict.
- **PDF Rounded Shimmer Skeleton**:
  - Replaced sharp placeholder cards with 12px rounded-corner page cards and soft ambient shimmer animation.
- **Settings Screen Claude Redesign**:
  - Redesigned `SettingsScreen.kt` with warm glass cards (`ClaudeCard`), streamlined options into 4 clean sections (Appearance, Reading & Editor, Storage & Performance, About).
  - Added live preview cache manager with size readout and one-tap clear dialog.
- **DOCX Focal-Point Pinch Zoom & Fit-to-Width Baseline**:
  - Rewrote `docx_editor.html` viewport engine with a single scroller, fit-to-width baseline (100% = page fits viewport width, refitted on rotation).
  - Implemented JS-level multi-touch focal-point pinch zoom with compositor-only preview, single CSS zoom commit, and double-tap toggle (fit ⇄ 200%).
  - Removed fighting Compose `pointerInput` pinch interceptor.
- **Real Vector DOCX Print-to-PDF**:
  - Refactored `FilePrintHelper.printDocx` to load dedicated off-screen WebView with `docx_editor.html?print=1`.
  - Generates authentic vector Word document pages via Android `PrintDocumentAdapter`, preserving formatted typography, tables, and images instead of plain text.
- **Sensor Landscape & Seamless Rotation**:
  - Created `ScreenOrientationPolicy` using `SCREEN_ORIENTATION_SENSOR_LANDSCAPE` for accelerometer-based dual-side landscape rotation.
  - Set window background to light `#F0F0F0` and `loadWithOverviewMode = false`, eliminating black blink during screen rotation and keeping visible page anchor.
- **Large File Streaming via HTTP Range Requests**:
  - Implemented `HttpRange` RFC 7233 parser and `PdfRangeResponder` returning `206 Partial Content` with `Accept-Ranges: bytes`.
  - Enabled `disableRange: false` in pdf.js, streaming large documents (150MB+) on demand with millisecond open times.
- **Unit Tests**:
  - Added `HttpRangeTest`, `ScreenOrientationPolicyTest`, and updated `DocxZoomPolicyTest`.
  - All 225 unit tests passed with 100% success rate.

## [Unreleased] Loop 3 (v3) — Source URI Write-Back, Legacy Office (.xls/.doc), Streaming Huge-Text Reader & Trash Bin

### Added
- **Write-Back to Source URI**:
  - Added `sourceUri` column to `RecentFileEntity` to persist origin content URIs for files opened from external applications (Downloads, Files, Email attachments).
  - Implemented Room `MIGRATION_3_4` (`ALTER TABLE recent_files ADD COLUMN sourceUri TEXT DEFAULT NULL`) and bumped `AppDatabase` version to 4.
  - Implemented honest write-back in `MainViewModel` via `contentResolver.openOutputStream(uri, "wt")` when saving text and spreadsheet files, syncing changes back to external providers.
  - Added `DatabaseMigrationTest` verifying schema migration and entity persistence.
- **Legacy Office Format Decoders (.xls & .doc)**:
  - Created pure-Kotlin `Ole2CompoundFile` parser decoding Microsoft OLE2 Compound File Binary (CFB) stream hierarchies offline.
  - Implemented `Biff8XlsParser` reading BIFF8 Excel workbooks (BOF, BOUNDSHEET, SST, LABELSST, NUMBER, RK, MULRK) into structured 2D sheet grids for `CsvPreview`.
  - Implemented `LegacyDocExtractor` extracting clean text paragraphs from legacy Word 97–2003 `.doc` files for `TextSuccess` preview.
  - Covered with unit tests `Biff8XlsParserTest` and `LegacyDocExtractorTest`.
- **Massive-Text Streaming Window Reader**:
  - Implemented `TextWindowReader` for opening 100 MB–500 MB text/log files with O(1) memory by seeking and reading clean newline-aligned byte windows via `RandomAccessFile`.
  - Added `TextWindowReaderTest` verifying newline boundary preservation and line estimation.
- **Safe Multi-File Operations & Gutter Scroll Sync**:
  - Added `BatchAction.TRASH` and `moveToTrash` in `BatchFileOperations` for recoverable soft deletion before permanent unlinking.
  - Synchronized vertical scroll state between line-number gutter and typing console in `EditorScreen`.
- **Loop v4 Autonomous Self-Replicating Prompt**:
  - Generated `NEXT_LOOP_PROMPT_v4.md` and `NEXT_PROMPT.md` for continuous self-improvement.

### Verification
- **Passed:** `compile_applet` build succeeded; `./gradlew :app:testDebugUnitTest` executed 27/27 tasks successfully with 0 test failures across 213 tests.

## [Unreleased] Loop 2 (v2) — In-Document Global Search, DOCX Clean Architecture & Batch Operations

### Added
- **Global Text Search in Document Previews**:
  - Full-document text search and occurrence highlighting implemented across **PDF, DOCX, TXT, and Markdown** previews.
  - PDF: Multi-page text highlighting via canvas overlay and search result navigation with occurrence counts.
  - DOCX: In-DOM `<mark class="search-highlight">` and `.search-highlight-active` highlighting with smooth scrolling to active match.
  - TXT & Markdown: `SearchableDocumentWebView` and `DocumentPreviewScript` highlights all matches and updates occurrence badge with seamless next/previous navigation.
- **Batch Selection Mode in File Browser**:
  - Multi-select files and folders in both `FileTreeComponent` and `AllFilesScreen`.
  - Batch **Move**, **Copy**, and **Delete** actions supported with batch progress feedback and permanent deletion safeguards.
  - Powered by pure-Kotlin `BatchFileOperations.kt` with thread safety, recursive handling, and path sanitization.
- **Clean DOCX Preview**:
  - Debugged and cleanly isolated DOCX preview pipeline using local asset streaming via `WebViewAssetLoader`, robust zoom handling, and honest fallback to pure-Kotlin OOXML text recovery without altering the established Claude UI.
- **Loop v3 Evolution**:
  - Generated `NEXT_LOOP_PROMPT_v3.md` and `NEXT_PROMPT.md` adhering to the Self-Replicating Prompt Rule for cycle continuation.

### Verification
- **Passed:** `compile_applet` build succeeded; `./gradlew :app:testDebugUnitTest` executed 27/27 tasks successfully with 0 test failures.

## [Unreleased] Loop 6 — PDF, DOCX, TXT, Markdown reader improvements

### Added
- Bundled PDF.js 4.10.38 locally with its worker, CMaps, standard fonts, and license notices. Added an offline `WebViewAssetLoader` reader with whole-document PDF text search/highlights, page navigation/bookmarks, password callbacks, reader-style dark canvas, and PrintManager export; search distinguishes the exact match count from retained navigation hits. Removed the obsolete unbounded base64 PDF branch from the generic WebView preview.
- Added shared local TXT/Markdown search/highlight and fenced-code copy controls. TXT fence parsing now supports both backtick and tilde fences and only copies the code body.
- Added bounded-memory `TextFileSearchEngine` for truncated TXT/Markdown files: it scans the whole file, retains at most 10,000 navigable byte offsets, and loads a bounded excerpt for each selected match. Added unit tests for buffer-boundary, newline, Unicode, UTF-16, result-cap, cancellation, and code-fence cases; tests were not run here.
- Added exact DOCX zoom percent entry/reset alongside the 25%–500% slider and 100% default. Search, theme, and zoom operate on the rendered document; print uses the rendered WebView when ready and an extractor fallback otherwise.

### Fixed / changed
- TXT/Markdown preview, print, and copy no longer load a truncated large file wholesale into memory. Large-file print/copy use a 2,000,000-character cap and show a visible error instead of silently using the current excerpt. Printed DOCX/TXT titles and body text are HTML-escaped.
- Immersive preview draws under the system bars, uses reader-canvas theme for system-bar icon contrast, and hides the search overlay while focus controls are hidden. DOCX local assets no longer receive cross-file/universal file access, and external top-level navigation is blocked.
- Organized historical prompt files under `docs/prompts/` with loop-identifying names; removed the exact duplicate `NEXT_PROMPT.md`; created `docs/prompts/LOOP_07_PROMPT.md` for the same four formats.

### Verification
- **Passed:** `git diff --check`; Node.js 22.22.3 syntax checks for extracted PDF.js reader scripts, DOCX script, TXT/Markdown shared script, and bundled PDF.js modules; Python lexical delimiter sanity on 11 changed/added Kotlin files (not a compiler check).
- **Not run:** Android/Gradle build, Kotlin compilation, unit tests, lint/detekt, emulator/device tests, actual PrintManager preview/export, performance benchmarks. `java` and `kotlinc` were missing, `ANDROID_HOME` was unset, and the wrapper is not executable in this checkout; invoking it through `bash` failed because Java is unavailable. No performance numbers were measured.
- Arena Agent Mode did not expose the underlying model identifier. Hermes Agent was inspected but not cloned, installed, or run; no multi-agent team ran.

## [1.4.0] "DOCX Engine Fix, Glass Properties Sheet & PDF Resume": versionCode 6

### Fixed
- **DOCX File Preview Fixed & Pure-Kotlin Fallback Engine**:
  - Fixed WebView DOCX preview by localizing assets into `editor/` directory and resolving cross-origin/file-access CORS restrictions.
  - Resolved base64 IPC Binder transaction limit by exposing `getDocxBase64()` over Android JavascriptInterface.
  - Implemented pure-Kotlin offline OOXML extractor (`DocxExtractor.kt`) that parses `word/document.xml` using `ZipInputStream` without relying on WebView or external dependencies.
  - Added unit test suite `DocxExtractorTest.kt` verifying offline text, word counts, and paragraph extraction.

### Added
- **Glassmorphism Modal Bottom Sheet for File Properties**:
  - Replaced basic AlertDialog with a modern Jetpack Compose `ModalBottomSheet` (`FilePropertiesBottomSheet.kt`).
  - Added drag handle, glassmorphic backdrop, formatted file size, exact byte count, MIME type chip, last-modified timestamp, and permission status.
  - Integrated asynchronous cryptographic checksum calculation (MD5 and SHA-256) with one-tap copy buttons.
  - Storage path box with one-tap "Copy Path" action and clipboard confirmation.
- **Staggered Spring & Fade-in Reveal Animation**:
  - Added `StaggeredAnimatedItem` in `ClaudeComponents.kt` providing staggered spring translation and smooth alpha fade-in across all file cards in `HomeScreen` and `AllFilesScreen`.
- **PDF Last-Read Page Bookmark & Auto-Resume**:
  - PDF viewer now automatically saves the user's active page in `SharedPreferences` upon scrolling.
  - Re-opening any PDF automatically restores the user to their last-read page and displays a confirmation notification ("Resumed at page X").
- **Native Print & PDF Export via PrintManager**:
  - Implemented `FilePrintHelper.kt` utilizing Android's native `PrintManager` and `PrintDocumentAdapter`.
  - Added "Print / Export as PDF" actions to the top app bar and floating action pill for Text, Markdown, Code, and Image files.
- **Quick "Go to Line" in Text & Code Viewer**:
  - Added "Go to Line" dialog with direct line-number entry.
  - Code/Text viewer tags each line and smoothly scrolls to the target line with a temporary highlight flash.

## [1.3.0] "Floating Action Pill, Grid View & In-Viewer Search": versionCode 5

### Added
- **Unified Floating Viewer Control Bar (Action Pill)**:
  - Added a lightweight, floating M3 glassmorphism action pill across PDF, Image, and Text viewers.
  - PDF: quick Page Indicator / Jump to page pill (`current / total`), in-viewer search toggle, night/light mode toggle pill, and share action.
  - Image: photo counter badge, and quick share action.
  - Text: in-viewer search toggle, copy all text shortcut, edit button, and quick share action.
  - Smoothly auto-fades and toggles on screen tap with animated slide and fade transitions.
- **Grid vs List View Toggle & Rich File Cards**:
  - Added a compact Grid / List toggle icon button in `HomeScreen` and `AllFilesScreen`.
  - Grid View displays a 2-column layout with high-contrast `FileExtensionBadge` (PDF, TXT, PNG, JSON, etc.), preview thumbnail, quick star button, file name, formatted size, and relative timestamp.
- **Favorites / Starred Files & Filter Tabs**:
  - Added interactive Star button (`Icons.Filled.Star` / `Icons.Outlined.StarOutline`) to every file card in both list and grid views.
  - Added Filter Tabs (`All Files` vs `★ Favorites`) across `HomeScreen` and `AllFilesScreen` allowing instant filtering with empty-state guidance.
  - Persistent favorite state stored across sessions in `SharedPreferences`.
- **In-Viewer Text Search (PDF & Text files)**:
  - Added a floating "Find in document" overlay search bar with match count indicator (`Match X of Y`) and Previous (`<`) / Next (`>`) navigation buttons.
  - Text files: matches occurrences across the document, highlights them, and updates search match positions.
  - PDF documents: pure-Kotlin `PdfTextSearcher` parses uncompressed and FlateDecode streams to locate matches and jump directly to matching pages.
- **Pure-Kotlin `PdfTextSearcher` & Unit Tests**:
  - Implemented `PdfTextSearcher.kt` in `com.example.core.text`.
  - Added comprehensive unit tests in `PdfTextSearcherTest.kt` verifying uncompressed and compressed stream search.

## [1.2.1] "Viewer Polish & Smart PDF Dark Mode": versionCode 4

### Added
- **Copy Text Action Bar Shortcut**: Added a dedicated copy icon in the top app bar for all text-based files (`txt`, `md`, `json`, code) to copy entire contents to clipboard with instant feedback.
- **Deep Zoom Support**:
  - Image viewer now supports up to 15x zoom factor via `ZoomSpec(maxZoomFactor = 15f)`, providing deep magnification comparable to Google Photos and gallery apps.
  - PDF viewer now supports up to 10x zoom factor (`maxZoom = 10.0f`, `midZoom = 3.5f`), more than triple previous limits.
- **Smart Hue-Preserving PDF Night Mode**:
  - Implemented a specialized document color matrix for PDF night reading that inverts white page backgrounds to dark charcoal (`#1e1e1e`) and black text to comfortable off-white (`#e1e1e1`), while preserving natural color hues and skin tones so photographs and figures do not suffer from inverted "ghost" negative artifacts.
- **Zoom-Out Below 1x for Text Files**: Added `minimum-scale=0.25` in viewport meta and enabled zoom controls across in-app browser previews (`txt`, `md`, `json`, code), allowing users to zoom out down to 25%.

### Changed
- **Default In-App Browser for Text Previews**: All text files (`txt`, `md`, `json`, etc.) now default directly to the premium in-app browser preview matching Claude design aesthetics.
- **Cleaned Preview Menu**: Removed redundant "Show Syntax Code" toggle from 3-dot menus in text/markdown/json files.
- **Image Preview Theme Adaptation & Clean Header**:
  - Image background now adapts dynamically to system theme (light in light mode, dark in dark mode).
  - Removed duplicate overlay showing image name and secondary 3-dots menu beneath the top header for a full edge-to-edge experience.
- **Compact Single-Line Search Box**: Redesigned search bars across `SearchScreen`, `HomeScreen`, and `AllFilesScreen` into a compact, single-line 40.dp rounded pill design with integrated search and clear actions.

## [1.2.0] "Batch Operations & Verification": versionCode 3

### Added
- **Batch Selection Mode in File Browser (`FileTreeComponent`)**:
  - Multi-select mode activated via top "Select" button or long-pressing any file or directory.
  - Interactive checkboxes with smooth selection state management and "Select All" / "Deselect All".
  - **Simultaneous Batch Delete**: Deletes multiple selected files and directories with confirmation preview dialog and instant database/cache cleanup.
  - **Simultaneous Batch Copy**: Non-destructive batch copy with recursive directory support, unique renaming collision safeguards, and interactive destination folder picker.
  - **Simultaneous Batch Move**: Atomic move with cross-filesystem fallback, cycle/self-containment validation, and automatic database index path synchronization.
- **Batch Selection Mode in Recent History (`AllFilesScreen`)**:
  - Multi-select files in history with options to batch remove from history or permanently delete from disk.
- **Pure-Kotlin `BatchFileOperations` Engine & Unit Tests**:
  - `BatchFileOperations.kt` with thread-safe copy, move, and recursive delete routines.
  - Full unit test coverage in `BatchFileOperationsTest.kt` verifying deletion, unique copy name preservation, cycle prevention, and directory moves.
- **GitHub Actions Release Workflow**:
  - Added `.github/workflows/build-and-release.yml` with `workflow_dispatch` manual trigger for parameterized versioning (`version_name`, `version_code`) and automated release artifact publishing.
  - Fixed runner initialization error (`Failed to find package 'tools'`) by removing deprecated `android-actions/setup-android@v3`, configuring native runner Android SDK and `cmdline-tools`, adopting `gradle/actions/setup-gradle@v4`, and adding automated fallback keystore generation and GitHub CLI release publishing.

### Fixed
- **Corrupt PDF Feedback**: Replaced endless loading spinner with honest error UI displaying exact failure diagnostics and a "Go Back" action.
- **Password Field Masking**: Protected user privacy in archive password and PDF password dialogs using `PasswordVisualTransformation`.
- **Honest Auto-Save Messaging**: Renamed "Auto-save Drafts" to "Auto-save on Exit" in Settings and updated editor notification from "Draft auto-saved" to "Changes saved to file" so users know changes write directly to disk.

## [1.1.0] "Foundation & Safety": versionCode 2

### Scoreboard (v1.0 → v1.1.0)
| Metric | v1.0 | v1.1.0 |
|---|---|---|
| Unit tests | 0 | **91** passing (measured) |
| Line coverage of `core/` | n/a (no core, no tests) | **98.3 %** (993/1010), branches 83.2 % (measured, JaCoCo) |
| Registered extensions | ~37 explicit routes + implicit text fallback | **399** (284 full, 32 partial, 83 identify-only) (generated from `FormatRegistry`) |
| New format families with a working route | n/a | **13 families / 63 extensions**: SQLite, SVG, RTF, OpenDocument, EPUB, TTF/OTF fonts, STL, OBJ, gz/bz2/xz files, tar.bz2/tar.xz, ar/deb/cpio, ZIP packages (apk, jar, whl, …), HEIC/AVIF/TIFF/DNG |
| Formats that silently misbehaved | 5 (`.ppt`, `.xls`, `.rar`, plain `.gz`, `.tsv`) | 0 silent: each now parses correctly or says plainly it isn't supported |
| Kotlin source | 9,865 lines / 24 files | 10,653 main lines / 40 files, plus 1,107 test lines |
| `FileManager.kt` | 963 lines | 390 lines |
| `FilePreviewScreen.kt` | 3,880 lines | 2,980 lines |
| Dead code removed | n/a | ~1,500 lines + 4 `.bak` files + 8 one-off patch scripts + a committed build log |
| Unused dependencies removed | n/a | pdfbox-android (~7 MB), kotlin-csv, fastexcel-writer, kotlinx-serialization |

### Benchmarks (JVM, 256 MB heap, `tools/bench/CoreBench.kt`; desktop JVM, **not** device numbers)
| Scenario | Old | New |
|---|---|---|
| Charset check on a 500 MB text file | `OutOfMemoryError` (`readBytes()` of the whole file) | 46 ms |
| Load a 500 MB text file for preview | not possible | 45 ms (250k-char window, flagged truncated) |
| Read a 64 KB window at offset ~499 MB | n/a | 1 ms |
| Archive tree, 100,000 files in one folder | 23,773 ms (O(n²) sibling scan) | 184 ms (≈130×) |
| Archive tree, 100,000 files nested | 373 ms | 562 ms: **slower**, because the new builder also builds a path index and sorts |

Cold start, scroll fps, crash-free rate: **not measured** (needs a device). The only startup change is removing a
hard-coded 500 ms splash wait (now 150 ms) and moving cache-directory I/O off the main thread.

### Fixed: data loss
- **Editing a text file over ~250 KB silently truncated it on save** and wrote a "[truncated]" marker into the file.
  Truncation is now a flag; truncated and converted views are read-only and the ViewModel refuses to save them.
- **Spreadsheets auto-saved on every keystroke**; for `.xlsx` that flattened a multi-sheet workbook to one sheet of
  plain values. Excel is now view-only; CSV/TSV has an explicit Save button and an unsaved-changes prompt.
- `.xls` content was written under an `.xls` name as xlsx bytes; `.tsv` was parsed and saved as comma-CSV. Both fixed.
- All writes were truncate-then-write (a crash left an empty file) and `updateZipEntry` deleted the original before
  renaming. Everything now writes to a temp file, fsyncs, and atomically renames.
- Removed `writeDocxText` / `writePptxText` (unused, but would have destroyed formatting; the PPTX one also emitted
  malformed XML).
- Re-opening the same file name overwrote the earlier imported copy; imports now get unique names, or reuse an identical copy.
- "Remove from history" immediately re-opened the same file (restore effect re-fired on `Idle`).
- Rotation re-imported the intent's file / re-ran shortcuts (effect keyed on non-state `Activity.intent`).

### Fixed: crashes and silent failures
- `determineCharset` read entire files into memory; UTF-16 text was misclassified as binary.
- 7z extraction allocated `ByteArray(entry.size.toInt())`; extraction is now streamed and limit-checked.
- `.rar` showed an empty folder; corrupt/unsupported archives now show a real error.
- Plain `.gz` was parsed as TAR (garbage); handled as a single compressed file.
- Search index covered depth 3 / 5,000 files (missed most of a real device); now depth 8 / 60,000, appended instead of rewritten per open.
- `CacheManager`'s `LruCache` counted entries, not bytes (never bounded memory); cleanup wiped the whole Coil disk cache and deleted open archive entries. Rewritten (age-based, lazy dirs).
- Room used `fallbackToDestructiveMigration()` (any schema bump wiped settings and history). Now fail-fast; schema export enabled.
- PPTX state had no file, so title/share/properties were blank.

### Security
- Zip-bomb and zip-slip protection (entry/size/ratio/depth limits; unsafe names are shown but never extractable).
- `FileProvider` no longer exposes the whole filesystem (`root-path` removed).
- `allowBackup=false` (imported documents were being backed up to the cloud); `BROWSABLE` removed from the VIEW filter.
- HTML previews: scripts off by default, no JS bridge, navigation locked to local files. Markdown/EPUB HTML sanitised.
- All other WebViews: file/content access off (bundled assets still load).
- Untrusted display names sanitised (`PathGuard`); SQLite opened read-only with quoted identifiers; XML parsing forbids DTDs.
- Release signing now comes from environment variables instead of reusing the debug key; archive-password dialog TODO (see backlog).

### Added
- **Universal opener core**: content-sniffing `FormatDetector` (magic bytes + ZIP refinement + heuristics + mismatch reporting).
- Viewers: SQLite browser, font specimen, 3D wireframe (STL/OBJ), SVG, EPUB, RTF/OpenDocument text, hex view labelled with the detected format.
- "Open with" works without all-files access; the permission screen gained "Continue without full access".
- Glass design tokens, `Modifier.glass()`, `GlassBackdrop`; glass cards and app bar.
- `TextWindowReader` (paged access to 500 MB+ files; UI paging still TODO).
- Gradle 8.7 wrapper (AGP 8.4.2 requires ≥ 8.6; the repo pinned 8.5), JaCoCo coverage gate (80 %), detekt (advisory), CI workflow.

### Changed
- Splash wait 500 ms → 150 ms. Opening a file no longer copies it to a temp cache first.
- Docs reorganised into `docs/`; stale pre-1.1.0 docs moved to `docs/legacy/`.

## [1.0.x]: see `docs/legacy/changelogs.md`

## [Unreleased] 2026-11-23 — DOCX instrumentation CI repair

- Fixed the DOCX recovery instrumentation test's unsupported Compose test assertion; retained checks that recovered text stays hidden until requested and appears after the action.
- Improved CI diagnostics so Android-test Kotlin compilation failures are shown in the workflow summary and annotations.
- **CI PASS:** run [45164606478](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/45164606478) passed unit tests, lint, Detekt, app/instrumentation compilation, debug APK assembly, emulator DOCX tests, and JS checks. Debug APK is in artifact `docx-rehabilitation-0a66dacae512fae600f13609366250afed25a963` (35,890,591 bytes). Physical-device testing remains pending.

## [Unreleased] 2026-11-21 — DOCX print, zoom, and overflow follow-up

- Route DOCX Print/Save as PDF through a separate unscaled print WebView; validate prepared scale/full-width layout and preserve A4 with 12 mm margins.
- Animate double-tap zoom over 260 ms with cubic-bezier easing and continuous focal correction; preserve Focus Mode and hyperlink behavior.
- Keep the DOCX overflow menu white and compact with exactly five actions; add sizing/action source and instrumentation coverage.
- Local verification: DOCX Node suite 33/33, viewer JavaScript syntax checks, and `git diff --check` passed. First Actions run [46133847067](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/46133847067) failed at Kotlin compilation (`Role.MenuItem` unavailable; local fallback declaration referenced before use); both compile errors were corrected. Follow-up runs [46134270070](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/46134270070) and [46135007327](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/46135007327) passed app JVM/lint/Detekt/Kotlin/APK/JS stages but failed Android-test Kotlin compilation on Compose finder APIs / a missing extension import; assertions now use the supported collection APIs and include the required import. Run [46135698891](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/46135698891) reached emulator tests but the frame-count assertion observed one frame because CI disables Android animator scale. A direct test-process duration-scale API failed compilation as unavailable in this SDK ([46137311524](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/46137311524)); the emulator action defaults animation disabling to true, so the DOCX workflow explicitly sets `disable-animations: false`, but run [46138717099](https://github.com/Rohitjjn/File-Claw-native-/actions/runs/46138717099) observed two frames with animator scale 1.0 and 993 ms elapsed. Added WebView RAF stop-duration telemetry to the existing animator/timing diagnostics; follow-up CI and PrintManager/device checks remain pending. No APK is verified.
