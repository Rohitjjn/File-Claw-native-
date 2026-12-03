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

test('Markdown and TXT previews wire 60fps double-tap zoom, live DocumentFastScroller, and non-destructive copy-save', () => {
  const textViewers = read('app/src/main/java/com/example/ui/preview/viewers/TextDocumentPreviews.kt');
  const gestures = read('app/src/main/java/com/example/ui/preview/viewers/TextWebViewGestures.kt');
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  const dialogs = read('app/src/main/java/com/example/ui/preview/chrome/PreviewDialogs.kt');

  assert.match(textViewers, /installTextGestureListeners\(/);
  assert.match(textViewers, /animateTextDoubleTapZoom\(/);
  assert.match(textViewers, /DocumentFastScroller\([\s\S]*?testTag = "text_page_scrubber"/);
  assert.match(gestures, /ValueAnimator\.ofFloat\(0f, 1f\)/);
  assert.match(gestures, /duration = 260L/);
  assert.match(gestures, /PixelCopy\.request/);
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
  assert.match(props, /SectionLabel\("FORMAT DETAILS"\)/);
  assert.match(props, /SectionLabel\("INTEGRITY & CHECKSUMS"\)/);
  assert.match(zip, /summarizeArchive\(zipRoot\)/);
  assert.match(zip, /UnfoldMore/);
});

