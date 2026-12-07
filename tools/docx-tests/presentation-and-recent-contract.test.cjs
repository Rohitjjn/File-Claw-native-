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

test('Presentation viewer streams via WebViewAssetLoader with zero Base64, supports PPT/ODP/PPTX, Claude orange Play tray, and overflow actions', () => {
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  const tray = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFloatingTray.kt');
  const menu = read('app/src/main/java/com/example/ui/preview/chrome/PreviewOverflowMenu.kt');
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
  const host = read('app/src/main/java/com/example/ui/preview/pptx/PptxWebViewHost.kt');
  const html = read('app/src/main/assets/editor/pptx_editor.html');
  const printHelper = read('app/src/main/java/com/example/utils/FilePrintHelper.kt');

  assert.match(vm, /data class PptxSuccess\(val file: RecentFileEntity\)/);
  assert.doesNotMatch(vm, /webDocument\(/);
  assert.match(vm, /FileKind\.PPTX -> FileContentState\.PptxSuccess/);
  assert.match(vm, /PptxPreviewPolicy\.ODF_PRESENTATION_EXTENSIONS/);
  assert.match(vm, /"ppt" -> FileContentState\.PptxSuccess/);

  assert.match(host, /WebViewAssetLoader\.Builder\(\)/);
  assert.match(host, /onRenderProcessGone/);
  assert.match(host, /loadPptxFromUrl/);
  assert.match(html, /function loadPptxFromUrl\(/);
  assert.doesNotMatch(html, /<div id="toolbar">/);

  assert.match(tray, /val isPresentation: Boolean = false/);
  assert.match(tray, /if \(state\.isPresentation\)/);
  assert.match(tray, /PreviewTrayAction\.START_SLIDESHOW/);
  assert.match(tray, /ClaudeSquarePlayButton\(/);
  assert.match(tray, /testTag = "tray_slideshow_play_button"/);
  assert.match(tray, /Icons\.Default\.PlayArrow/);

  assert.match(menu, /isPresentation: Boolean = false/);
  assert.match(menu, /"Start Slideshow"/);
  assert.match(menu, /"Go to Slide"/);
  assert.match(menu, /"Find in Slides"/);

  assert.match(surface, /PreviewTrayAction\.START_SLIDESHOW/);
  assert.match(surface, /FilePrintHelper\.printPresentation\(/);
  assert.match(printHelper, /fun printPresentation\(/);
});

test('Low-end device optimizations eliminate sync listFiles in Compose rows and bound thumbnail caches by KiB', () => {
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const browserViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const thumbFile = read('app/src/main/java/com/example/ui/component/MediaThumbnailOrIcon.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');

  // Ensure sync item.listFiles() is no longer inside LazyColumn composition of FolderBrowserView
  const folderBrowserSlice = folderViews.slice(folderViews.indexOf('fun FolderBrowserView('), folderViews.indexOf('fun TrashVaultView('));
  assert.match(folderBrowserSlice, /folderChildCounts/);
  assert.match(folderBrowserSlice, /withContext\(Dispatchers\.IO\)/);
  assert.doesNotMatch(folderBrowserSlice.slice(folderBrowserSlice.indexOf('LazyColumn(')), /item\.listFiles\(\)/);

  // Ensure Coil grid thumbnails are size-bounded
  assert.match(browserViews, /\.size\(280\)/);
  assert.match(browserViews, /\.size\(260\)/);

  // Ensure LruCaches measure allocationByteCount in KiB instead of unconstrained item count
  assert.match(thumbFile, /allocationByteCount \/ 1024/);
  assert.match(thumbFile, /getScaledFrameAtTime/);
  assert.match(repo, /allocationByteCount \/ 1024/);
  assert.match(repo, /ensureActive\(\)/);
});
