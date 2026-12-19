const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = rel => fs.readFileSync(path.join(root, rel), 'utf8');

test('Sidebar Recent list and Home Recent cards replace X/star/chevron with 3-dot menu (Select, Favourite, Properties, Remove from history) and support multi-select', () => {
  const home = read('app/src/main/java/com/example/ui/screens/HomeScreen.kt');
  const recentComp = read('app/src/main/java/com/example/ui/component/RecentHistoryComponents.kt');

  assert.match(recentComp, /fun RecentHistoryOverflowMenu\(/);
  assert.match(recentComp, /label = if \(isSelected\) "Deselect" else "Select"/);
  assert.match(recentComp, /label = if \(isFavorite\) "Remove favourite" else "Favourite"/);
  assert.match(recentComp, /label = "Properties"/);
  assert.match(recentComp, /label = "Remove from history"/);
  assert.match(recentComp, /fun RecentSelectionHeaderStrip\(/);
  assert.match(recentComp, /fun RecentSelectionActionBar\(/);

  // Sidebar tab 0 and Home cards must use MoreVert + RecentHistoryOverflowMenu
  assert.match(home, /Icons\.Default\.MoreVert/);
  assert.match(home, /RecentHistoryOverflowMenu\(/);
  assert.match(home, /home_recent_more_\$\{file\.id\}/);
  assert.match(home, /drawer_recent_more_\$\{file\.id\}/);
  assert.match(home, /RecentSelectionHeaderStrip\(/);
  assert.match(home, /RecentSelectionActionBar\(/);
  assert.match(home, /FilePropertiesOverlayPanel\(/);
  assert.doesNotMatch(home, /contentDescription = "Remove from history"[\s\S]*Icons\.Outlined\.Close/);
  assert.doesNotMatch(home, /home_recent_more_\$\{file\.id\}[\s\S]*Icons\.Default\.ChevronRight/);
  assert.doesNotMatch(home, /drawer_recent_more_\$\{file\.id\}[\s\S]*Icons\.Default\.ChevronRight/);
});

test('Presentation viewer unifies on native NATIVE_DECK engine with compact chrome, Present autoplay/rotate, and visual PDF flattening', () => {
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  const policy = read('app/src/main/java/com/example/core/format/PptxPreviewPolicy.kt');
  const screen = read('app/src/main/java/com/example/ui/preview/pptx/PptxPreviewScreen.kt');
  const deck = read('app/src/main/java/com/example/ui/preview/pptx/PptxNativeDeckViewer.kt');
  const overlay = read('app/src/main/java/com/example/ui/preview/pptx/PptxSlideshowOverlay.kt');
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
  const printHelper = read('app/src/main/java/com/example/utils/FilePrintHelper.kt');

  assert.match(vm, /data class PptxSuccess\(val file: RecentFileEntity\)/);
  assert.doesNotMatch(vm, /webDocument\(/);
  assert.match(vm, /FileKind\.PPTX -> FileContentState\.PptxSuccess/);
  assert.match(vm, /PptxPreviewPolicy\.ODF_PRESENTATION_EXTENSIONS/);
  assert.match(vm, /"ppt" -> FileContentState\.PptxSuccess/);

  assert.doesNotMatch(policy, /WEB_STREAM/);
  assert.ok(!fs.existsSync(path.join(root, 'app/src/main/java/com/example/ui/preview/pptx/PptxWebViewHost.kt')));
  assert.match(screen, /PptxDeckCompactToolbar\(/);
  assert.match(screen, /PptxNativeDeckViewer\(/);
  assert.match(deck, /DeckZoomPolicy/);
  assert.match(overlay, /pptx_present_autoplay_toggle/);
  assert.match(overlay, /pptx_present_rotate/);

  assert.match(surface, /flattenPresentationForPrint\(/);
  assert.match(surface, /testTag\("pptx_flatten_progress"\)/);
  assert.match(printHelper, /fun printPresentation\(/);
  assert.match(printHelper, /flattenPresentationForPrint\(/);
  assert.doesNotMatch(printHelper, /#CC785C|#cc785c/);
});

test('Low-end device optimizations eliminate sync listFiles in Compose rows and bound thumbnail caches via Coil', () => {
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const browserViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const fsBrowser = read('app/src/main/java/com/example/data/filemanager/FileSystemBrowser.kt');
  const thumbFile = read('app/src/main/java/com/example/ui/component/MediaThumbnailOrIcon.kt');
  const cacheMgr = read('app/src/main/java/com/example/utils/CacheManager.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');

  // Ensure sync item.listFiles() is not inside LazyColumn/LazyVerticalGrid composition of FolderBrowserView
  const folderBrowserSlice = folderViews.slice(folderViews.indexOf('fun FolderBrowserView('), folderViews.indexOf('fun TrashVaultView('));
  assert.match(fsBrowser, /withContext\(Dispatchers\.IO\)/);
  assert.match(folderBrowserSlice, /FileSystemBrowser\.nextVisibleChunkLimit/);
  assert.doesNotMatch(folderBrowserSlice.slice(folderBrowserSlice.indexOf('LazyVerticalGrid(')), /item\.listFiles\(\)/);
  assert.doesNotMatch(folderBrowserSlice.slice(folderBrowserSlice.indexOf('LazyColumn(')), /item\.listFiles\(\)/);

  // Ensure Coil grid thumbnails use bounded target sizes and ordered contentUri -> File(path) fallback
  assert.match(browserViews, /FallbackPhotoAsyncImage\(/);
  assert.match(browserViews, /targetSizePx = 384/);
  assert.match(browserViews, /targetSizePx = 256/);
  assert.match(browserViews, /targetSizePx = 160/);
  assert.match(thumbFile, /object ThumbnailFallbackPolicy/);
  assert.match(thumbFile, /ThumbnailAttemptStage\.CONTENT_URI/);
  assert.match(thumbFile, /ThumbnailAttemptStage\.FILE_PATH/);

  // Ensure Coil MemoryCache & DiskCache are byte/percent-bounded and repo traversal checks ensureActive()
  assert.match(cacheMgr, /MemoryCache\.Builder\(context\)\.maxSizePercent\(0\.25\)/);
  assert.match(cacheMgr, /maxSizeBytes\(IMG_MB \* 1024L \* 1024L\)/);
  assert.match(repo, /ensureActive\(\)/);
});
