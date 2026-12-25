# Feature Matrix — File Claw Native

Status reflects **static + unit-test** evidence only. Runtime UI/hardware behavior is explicitly labeled `[UNVERIFIED: no emulator/device]`.

| Feature / Surface | Entry Point / Route | Key Owner Files | Automated Coverage | Status |
|---|---|---|---|---|
| App Shell, Edge-to-Edge, Shortcuts & Permission Gate | `MainActivity.kt` | `MainActivity.kt`, `StoragePermissionManager` | Indirect / Build-verified | WORKING (3 `printStackTrace()` calls queued in `F-004`) |
| Home Dashboard & Recent History | `home` | `HomeScreen.kt`, `RecentHistoryComponents.kt`, `FileManagerDashboard.kt` | Unit tests for sorting/models | PARTIAL (small `IconButton` touch targets `< 48.dp`, `F-002`) |
| All Files & Folder Tree | `all_files` / browser views | `AllFilesScreen.kt`, `FileTreeComponent.kt`, `FileManagerFolderAndMediaViews.kt` | Sort/Paging unit tests | PARTIAL (small `IconButton`s `F-002`; 3,675-line file size parked) |
| Global Search & Filters | `search` | `SearchScreen.kt`, `MainViewModel.kt`, `FileSortPolicy.kt` | Unit tests | PARTIAL (`e.printStackTrace()` in index cache `F-004`; small `IconButton`s `F-002`) |
| Sorting Engine (v31 contract, `FILENAME_MIXED`, real album open counts) | Browser / Media / Trash | `FileSortPolicy.kt`, `FileManagerModels.kt`, `FileManagerRepository.kt` | Verified Round 31 JVM tests | WORKING `[VERIFIED: Round 31]`; on-device MediaStore behavior `[UNVERIFIED: no device]` |
| File Operations (Copy / Move / Rename / Compress / Extract) | Dialogs / WorkManager | `FileTransferExecutor.kt`, `FileTransferWorker.kt`, `PathGuard` | Unit tests | WORKING (3 `!!` on `destinationDir`, noted in `F-005`) |
| Private Safe Vault & PIN UI | File Manager Private Safe | `PrivateSafePinUi.kt`, vault helpers | Vault unit tests | WORKING (do-not-touch crypto; 8 guarded `!!` noted in `F-005`) |
| Video Player (Editorial UI, Scrubber, Speed Sheet, Universal Formats) | `editorial_video_player` | `EditorialVideoPlayerScreen.kt`, `VideoOverlays.kt`, `VideoSheetsAndMenus.kt`, `VideoPlaybackController.kt`, `VideoMimePolicy.kt`, `VideoPlaybackErrorPolicy.kt`, `VideoQueueRepository.kt` | Verified Round 31 JVM tests | WORKING `[VERIFIED: Round 31]`; codec fallback `[UNVERIFIED: no device]` (1 guarded `!!` in `VideoQueueRepository.kt:191`) |
| Audio Player, Queue, Sleep Timer & Properties | `player` | `PlayerController.kt`, `PlayerSheetsAndModals.kt`, `PlayerDynamicVisuals.kt`, `PlaybackNotificationProvider.kt` | Unit tests | WORKING (`PlayerSheetsAndModals.kt:258,837,964` outer `IconButton`s are already 48.dp) |
| PDF Viewer, Search & Print | `preview` | `PdfWebViewHost.kt`, `PdfPrintPasswordVerifier.kt`, `PdfPrintFlattener.kt` | Unit tests + WebView hardening | WORKING (JS bridges reviewed; `allowFileAccess = false`) |
| DOCX Viewer & WebView Host | `preview` | `DocxPreviewScreen.kt`, `DocxWebViewHost.kt` | `164/164` Node contract tests | WORKING `[VERIFIED: Round 31]` |
| PPTX Native Deck Viewer | `preview` | `PptxNativeDeckViewer.kt`, `PresentationSlideExtractor.kt` | Unit tests | WORKING (3 `!!` in `PresentationSlideExtractor.kt`, `F-005`) |
| Text / Code Editor & Preview Chrome | `editor` / `preview` | `PreviewFindBar.kt`, `PreviewFloatingTray.kt`, `AppearanceBottomSheet.kt`, `DocumentOutlineBottomSheet.kt`, `FilePropertiesBottomSheet.kt`, `MainViewModel.kt` | Unit tests | PARTIAL (silent backup catch `F-004`, small `IconButton`s `F-002`) |
| CSV Spreadsheet Preview (`xspreadsheet`) | `preview` (`CsvPreview`) | `CodeAndCsvPreviews.kt`, `app/src/main/assets/xspreadsheet/` | None specific to sprite | PARTIAL (missing toolbar SVG sprite in editable mode, `F-003` / `Q-002`) |
| Media & Binary Previews + Share Fallback | `preview` | `MediaAndBinaryPreviews.kt` | Indirect | PARTIAL (2 `printStackTrace()` calls in share fallback, `F-004`) |
| 3D Mascot WebGL View | Dashboard / Mascot | `MascotView.kt`, `three.module.min.js` | SHA-256 verified | WORKING (`[VERIFIED: sha256sum]`; WebGL rendering `[UNVERIFIED: no device]`) |
| Global Theme & Palette | App-wide | `ui/theme/Color.kt`, `ui/theme/Theme.kt` | `contrast_check.py` | PARTIAL (4/14 tested pairs fail WCAG 2.2 AA; `AGENTS.md` conflict → `Q-001`) |
