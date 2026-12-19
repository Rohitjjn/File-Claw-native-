const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = rel => fs.readFileSync(path.join(root, rel), 'utf8');

test('legacy .doc files route into formatted DOCX pipeline and share DOCX print/reader support', () => {
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  const loader = read('app/src/main/java/com/example/ui/preview/docx/DocxDocumentLoader.kt');
  const cache = read('app/src/main/java/com/example/ui/preview/docx/DocxCacheManager.kt');
  const preview = read('app/src/main/java/com/example/ui/screens/FilePreviewScreen.kt');
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
  const printHelper = read('app/src/main/java/com/example/utils/FilePrintHelper.kt');

  assert.match(vm, /FileKind\.LEGACY_OFFICE[\s\S]*?"doc"\s*->\s*routeWordDocument\(file, entity\)/);
  assert.match(vm, /fun routeWordDocument\(/);
  assert.match(loader, /getOrConvertLegacyDoc/);
  assert.match(loader, /LegacyDocToDocxConverter\.convertToDocx/);
  assert.match(cache, /fun getOrConvertLegacyDoc\(/);
  assert.match(preview, /setOf\("docx", "docm", "dotx", "dotm", "doc"\)/);
  assert.match(surface, /usesReaderGestures[\s\S]*?"doc"/);
  assert.match(printHelper, /DocxDocumentLoader\(cache\)\.prepare\(docxFile\)/);
});

test('Markdown and TXT trays use Claude orange Edit pill, remove tray Share, and exclude Outline from TXT', () => {
  const tray = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFloatingTray.kt');
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');

  assert.match(tray, /enum class PreviewTrayKind \{ PDF, DOCX, IMAGE, MARKDOWN, TEXT \}/);
  assert.match(tray, /PreviewTrayKind\.MARKDOWN, PreviewTrayKind\.TEXT -> if \(state\.isEditMode\)/);
  assert.match(tray, /ClaudeActionPill\([\s\S]*?label = "Edit"[\s\S]*?testTag = "tray_edit_button"/);
  assert.match(tray, /color = MaterialTheme\.colorScheme\.primary/);
  assert.match(tray, /if \(state\.kind == PreviewTrayKind\.MARKDOWN\) \{\s*TrayIcon\(Icons\.AutoMirrored\.Outlined\.Toc/);
  assert.match(tray, /\} else \{\s*TrayIcon\(Icons\.Outlined\.FormatLineSpacing, "Jump to line", PreviewTrayAction\.JUMP_LINE/);

  // Only PDF and IMAGE keep Share in the bottom tray; MD/TXT do not
  const mdTextSection = tray.slice(tray.indexOf('PreviewTrayKind.MARKDOWN, PreviewTrayKind.TEXT'));
  assert.doesNotMatch(mdTextSection, /PreviewTrayAction\.SHARE/);

  // Document Outline is strictly restricted to MARKDOWN_EXTENSIONS (never txt)
  assert.match(surface, /hasOutline = activeFile\?\.extension\?\.lowercase\(\) in EditCopyStorage\.MARKDOWN_EXTENSIONS && !isEditMode/);
});

test('Markdown and TXT previews wire #zoom-layer double-tap zoom, live DocumentFastScroller, and non-destructive copy-save', () => {
  const textViewers = read('app/src/main/java/com/example/ui/preview/viewers/TextDocumentPreviews.kt');
  const gestures = read('app/src/main/java/com/example/ui/preview/viewers/TextWebViewGestures.kt');
  const support = read('app/src/main/java/com/example/ui/screens/DocumentPreviewSupport.kt');
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  const dialogs = read('app/src/main/java/com/example/ui/preview/chrome/PreviewDialogs.kt');

  assert.match(textViewers, /installTextGestureListeners\(/);
  assert.match(textViewers, /animateTextDoubleTapZoom\(/);
  assert.match(textViewers, /setSupportZoom\(false\)/);
  assert.match(textViewers, /DocumentFastScroller\([\s\S]*?testTag = "text_page_scrubber"/);
  assert.match(gestures, /window\.textDoubleTapAt/);
  assert.doesNotMatch(gestures, /ValueAnimator\.ofFloat|PixelCopy\.request|zoomBy\(|zoom-anchor-space/);
  assert.match(support, /id="zoom-layer"/);
  assert.match(support, /function textDoubleTapAt\(/);
  assert.match(support, /200ms cubic-bezier\(0\.25, 0\.1, 0\.25, 1\)/);
  assert.match(vm, /EditCopyStorage\.isNonDestructiveCopyExtension\(ext\)/);
  assert.match(vm, /EditCopyStorage\.resolveSaveDestination/);
  assert.match(dialogs, /EditCopyStorage\.isNonDestructiveCopyExtension/);
});

test('TXT edit tray excludes Bold and Italic while keeping Undo/Redo/Indent/History/Save', () => {
  const tray = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFloatingTray.kt');
  const editBlockStart = tray.indexOf('PreviewTrayKind.MARKDOWN, PreviewTrayKind.TEXT -> if (state.isEditMode)');
  const editBlockEnd = tray.indexOf('} else {', editBlockStart);
  const editBlock = tray.slice(editBlockStart, editBlockEnd);

  assert.match(editBlock, /if \(state\.kind == PreviewTrayKind\.MARKDOWN\)/);
  assert.match(editBlock, /PreviewTrayAction\.BOLD/);
  assert.match(editBlock, /PreviewTrayAction\.ITALIC/);
  assert.match(editBlock, /PreviewTrayAction\.UNDO/);
  assert.match(editBlock, /PreviewTrayAction\.REDO/);
  assert.match(editBlock, /PreviewTrayAction\.INDENT/);
  assert.match(editBlock, /PreviewTrayAction\.HISTORY/);
  assert.match(editBlock, /PreviewTrayAction\.SAVE/);
});

test('overflow menu drops Export modified copy, hides Print on ZIP/archives, and deleteRecentFile resets all open aliases', () => {
  const menu = read('app/src/main/java/com/example/ui/preview/chrome/PreviewOverflowMenu.kt');
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  const outline = read('app/src/main/java/com/example/ui/component/DocumentOutlineBottomSheet.kt');
  const props = read('app/src/main/java/com/example/ui/component/FilePropertiesBottomSheet.kt');
  const zip = read('app/src/main/java/com/example/ui/preview/viewers/ArchiveAndImagePreviews.kt');

  assert.doesNotMatch(menu, /Export modified copy/);
  assert.match(menu, /isPrintable: Boolean = true/);
  assert.match(menu, /if \(isPrintable\)\s*\{\s*add\(MenuItemSpec\("Print \/ Export as PDF"/);
  assert.match(surface, /isPrintable = fileState !is MainViewModel\.FileContentState\.ZipSuccess/);
  assert.match(surface, /activeExt !in setOf\("zip"/);

  assert.match(vm, /fun deleteRecentFile\(fileEntity: RecentFileEntity\)/);
  assert.match(vm, /openFileJob\?\.cancel\(\)/);
  assert.match(vm, /remove\("last_previewed_file_path"\)/);
  assert.match(vm, /getAllRecentFilesDirect\(\)/);

  assert.match(outline, /DocumentOutlineParser/);
  assert.match(outline, /OutlineFilterPill/);
  assert.match(props, /Alignment\.BottomCenter/);
  assert.match(props, /slideInVertically/);
  assert.match(props, /PropertyKeyValueRow/);
  assert.doesNotMatch(props, /INTEGRITY & CHECKSUMS/);
  assert.match(zip, /summarizeArchive\(zipRoot\)/);
  assert.match(zip, /UnfoldMore/);
});

test('DOCX stays light in dark mode with visible status bar icons, dark transitions avoid white blink, and Settings/FileIcon align', () => {
  const content = read('app/src/main/java/com/example/ui/preview/viewers/PreviewContent.kt');
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
  const topBar = read('app/src/main/java/com/example/ui/preview/chrome/PreviewTopBar.kt');
  const winEffects = read('app/src/main/java/com/example/ui/preview/chrome/PreviewWindowEffects.kt');
  const nightTheme = read('app/src/main/res/values-night/themes.xml');
  const themeKt = read('app/src/main/java/com/example/ui/theme/Theme.kt');
  const mainAct = read('app/src/main/java/com/example/MainActivity.kt');
  const settings = read('app/src/main/java/com/example/ui/screens/SettingsScreen.kt');
  const realisticIcon = read('app/src/main/java/com/example/ui/component/RealisticFileIcon.kt');

  assert.match(content, /DocxPreviewScreen\([\s\S]*?isNightMode = false/);
  assert.match(surface, /useLightChrome = isPdf \|\| isDocx \|\| activeExt in setOf\("docx"/);
  assert.match(topBar, /useLightChrome: Boolean = false/);
  assert.match(winEffects, /LaunchedEffect\(activity, extension, isDarkTheme, barsVisible\)/);
  assert.match(nightTheme, /claude_onyx/);
  assert.match(themeKt, /window\.setBackgroundDrawable\(ColorDrawable\(/);
  assert.match(mainAct, /NavHost\([\s\S]*?\.background\(MaterialTheme\.colorScheme\.background\)/);
  assert.match(settings, /FlowRow\(/);
  assert.match(realisticIcon, /buildDogEarPagePath/);
});

test('ZIP preview disables 1-tap focus toggle and renders Cobalt summary and neutral item cards', () => {
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
  const zip = read('app/src/main/java/com/example/ui/preview/viewers/ArchiveAndImagePreviews.kt');
  const textViewers = read('app/src/main/java/com/example/ui/preview/viewers/TextDocumentPreviews.kt');
  const support = read('app/src/main/java/com/example/ui/screens/DocumentPreviewSupport.kt');

  assert.match(surface, /val isArchivePreview =/);
  assert.match(surface, /if \(!usesReaderGestures\)[\s\S]*?!isArchivePreview/);
  assert.match(zip, /val accent = MaterialTheme\.colorScheme\.primary/);
  assert.match(zip, /testTag\("zip_summary_card"\)/);
  assert.match(zip, /testTag\("zip_extract_all_button"\)/);
  assert.match(zip, /color = if \(node\.isDirectory\) \{\s*MaterialTheme\.colorScheme\.surfaceVariant\.copy\(alpha = 0\.50f\)\s*\} else \{\s*MaterialTheme\.colorScheme\.surface\s*\}/);
  assert.doesNotMatch(zip, /claudeOrange|cardOrange|#FF8C00|#CC785C/i);

  // Round 18 TXT/MD WebViewAssetLoader offline serving & visible-render watchdog invariants
  assert.match(textViewers, /WebViewAssetLoader\.Builder\(\)/);
  assert.match(textViewers, /testTag\("txt_preview_retry_button"\)/);
  assert.match(support, /function notifyContentRendered\(/);
});
