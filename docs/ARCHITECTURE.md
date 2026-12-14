# File Claw Native — Architecture

## Core Principle

Pure Kotlin document parsing, archive safety, path sanitization, and deterministic UI/business policies live in `com.example.core` (zero `android.*` dependencies where practical) so they run fast on the JVM under JUnit. Android `data/`, `services/`, `utils/`, `viewmodel/`, and `ui/` layers adapt storage, MediaStore, WebViews, Room, and Compose around those boundaries.

## Package Layout (`app/src/main/java/com/example/`)

```
com.example
├── FileClawApp.kt              Application initialization + Coil setup
├── MainActivity.kt             Intent intake, edge-to-edge host, lifecycle hooks
├── core/
│   ├── archive/                ArchiveLimits, ArchivePaths, ArchiveActionHelper, ArchiveTreeBuilder
│   ├── csv/                    DelimitedParser, DelimitedWriter
│   ├── filemanager/            FileManagerRepository, PrivateVaultSecurity
│   ├── format/                 FormatRegistry, FormatDetector, MagicSniffer, TextHeuristics
│   ├── io/                     TextLoader, TextEncoding, TextSaver, TextWindowReader, AtomicFileWriter
│   ├── model3d/                MeshParser (STL, OBJ)
│   ├── search/                 StorageSearchIndex (one-time index + incremental updates)
│   ├── security/               PathGuard
│   ├── sqlite/                 SqlIdentifier
│   └── text/                   DocxExtractor, LegacyDocExtractor, OdfTextExtractor, RtfExtractor, EpubReader, HtmlSanitizer, PdfTextSearcher
├── data/                       Room (AppDatabase v5, RecentFileDao, SettingEntity), AppRepository, CacheManager, SmartCacheWorker
│   └── filemanager/            MediaStoreCategoryEngine, MediaStorePagingSource, ArchiveExtractor, CleanScanEngine, RecentDeviceFilesHelper
├── services/                   FileManager facade, SqliteBrowser
├── utils/                      ApkInstallHelper, FilePrintHelper, StoragePaths, HttpRange
├── viewmodel/                  MainViewModel (routing, preview state, archive extraction, search, recents)
└── ui/
    ├── component/              RealisticFileIcon, MediaThumbnailOrIcon, FilePropertiesBottomSheet, ClaudeComponents
    ├── filemanager/            FileManagerWorkspace, FileManagerDashboard, FileManagerBrowserViews, FileManagerFolderAndMediaViews, FileManagerDialogs, CleanHubScreen, CleanerDetailScreen, PrivateSafePinUi
    ├── mascot/                 MascotView (3D WebView + Canvas fallback)
    ├── preview/                PreviewScreenSurface, PreviewContent, viewers/ (ArchiveAndImagePreviews, PDF, DOCX, Markdown, HTML, etc.)
    ├── screens/                HomeScreen (sidebar drawer + Recent tab), SearchScreen, AllFilesScreen, SettingsScreen
    └── theme/                  Theme.kt, Color.kt, Glass.kt
```

## Opening & Browsing Pipelines

1. **Intake & Format Detection:** External URIs (`ACTION_VIEW`) or in-app taps route through `FormatDetector.detect` (8 KB sniff: magic bytes -> ZIP subtype -> heuristics).
2. **Preview Routing:** `MainViewModel` maps detected `FileKind` to a sealed `FileContentState` (`TextSuccess`, `CsvPreview`, `ZipPreview`, `ImagePreview`, `PdfPreview`, `DocxPreview`, `AudioVideo`, `Unsupported`, etc.).
3. **File Manager & Categories:** `FileManagerRepository` + `MediaStoreCategoryEngine` + Paging 3 (`MediaStoreEntriesPagingSource`, `RecentDeviceFilesPagingSource`) power Dashboard, 6 Categories (newest-first `DATE_DESC`), Photo Albums, Folder browser (`NAME_ASC`), Trash, and Private Safe.
4. **3D Mascot:** Offline `assets/mascot3d/` (`three.module.min.js` r160 + `mascot.js` + `index.html`) hosted via `WebViewAssetLoader` with CSP `connect-src 'none'` and automatic fallback to `MascotStaticCanvasFallback` if WebGL fails.

## Known Monolithic Hotspots (Preserved Intentionally)

Several coordinator files (`FileManagerFolderAndMediaViews.kt` ~3.7k lines, `FileManagerWorkspace.kt` ~3.1k, `FileManagerRepository.kt` ~3.0k, `FileManagerDialogs.kt` ~2.7k, `HomeScreen.kt` ~2.3k, `MainViewModel.kt` ~2.0k) are deliberately kept intact rather than speculatively split during UI/feature rounds to preserve state hoisting, Compose stability, and test hooks without churn.
