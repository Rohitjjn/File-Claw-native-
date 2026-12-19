const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = rel => fs.readFileSync(path.join(root, rel), 'utf8');

test('AndroidManifest declares media and storage permissions needed for File Manager', () => {
  const manifest = read('app/src/main/AndroidManifest.xml');
  assert.match(manifest, /android\.permission\.READ_MEDIA_IMAGES/);
  assert.match(manifest, /android\.permission\.READ_MEDIA_VIDEO/);
  assert.match(manifest, /android\.permission\.READ_MEDIA_AUDIO/);
  assert.match(manifest, /android\.permission\.READ_MEDIA_VISUAL_USER_SELECTED/);
  assert.match(manifest, /android\.permission\.READ_EXTERNAL_STORAGE/);
  assert.match(manifest, /android\.permission\.WRITE_EXTERNAL_STORAGE/);
  assert.match(manifest, /android\.permission\.MANAGE_EXTERNAL_STORAGE/);
});

test('Sidebar File System tab embeds Claude File Manager with animated maximize/minimize and hides settings footer', () => {
  const home = read('app/src/main/java/com/example/ui/screens/HomeScreen.kt');
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');

  assert.doesNotMatch(home, /FileTreeComponent\(/);
  assert.match(home, /listOf\("Recent",\s*"File System"\)/);
  assert.match(home, /animateFloatAsState/);
  assert.match(home, /drawerState\.snapTo\(DrawerValue\.Open\)/);
  assert.match(home, /if \(selectedDrawerTab == 0\)/);
  assert.match(home, /com\.example\.ui\.filemanager\.FileManagerWorkspace\(/);

  assert.match(vm, /KEY_FILE_MANAGER_MAXIMIZED = "file_manager_maximized"/);
  assert.match(vm, /fun setFileManagerMaximized\(maximized: Boolean\)/);
  assert.match(vm, /val isFileManagerMaximized: StateFlow<Boolean>/);
});

test('FileManagerDashboard renders 6-category Total Files grid, rounded quick pills, and interactive storage card', () => {
  const dash = read('app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt');

  assert.match(dash, /testTag\("fm_categories_grid"\)/);
  assert.match(dash, /FileManagerCategory\.PHOTOS/);
  assert.match(dash, /FileManagerCategory\.VIDEOS/);
  assert.match(dash, /FileManagerCategory\.AUDIO/);
  assert.match(dash, /FileManagerCategory\.DOCUMENTS/);
  assert.match(dash, /FileManagerCategory\.APKS/);
  assert.match(dash, /FileManagerCategory\.ARCHIVES/);
  assert.match(dash, /categories\.chunked\(3\)/);

  assert.match(dash, /label = "WhatsApp"/);
  assert.match(dash, /label = "Tags"/);
  assert.match(dash, /label = "Download"/);
  assert.match(dash, /label = "Trash"/);
  assert.doesNotMatch(dash, /label = "Bluetooth"/);
  assert.doesNotMatch(dash, /text = "Sources"/);

  assert.match(dash, /text = "Device Storage"/);
  assert.match(dash, /clickable\(onClick = onOpenInternalStorage\)/);
  assert.match(dash, /testTag\("fm_storage_details_button"\)/);
  assert.match(dash, /testTag\("fm_pill_safe"\)/);
  assert.match(dash, /testTag = "fm_pill_tags"/);
  assert.match(dash, /\.testTag\(item\.testTag\)/);
});

test('FileManagerSubHeader centers title, shows Select All in selection mode, and puts options inside 3-dot menu', () => {
  const views = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');

  assert.match(views, /val showSelectionHeader = isSelectionMode/);
  assert.match(views, /if \(selectedCount > 0\) "\$selectedCount selected" else "Select items"/);
  assert.match(views, /Alignment\.CenterStart/);
  assert.match(views, /Alignment\.Center\)/);
  assert.match(views, /Alignment\.CenterEnd/);
  assert.match(views, /if \(showSelectionHeader\)[\s\S]*fm_select_all_button/);
  assert.match(views, /fm_header_more_button/);
  assert.match(views, /HapticFeedbackType\.LongPress/);
  assert.match(folderViews, /HapticFeedbackType\.LongPress/);
});

test('FileManagerWorkspace shows search bar only on Dashboard, supports Tags route, compress, open-with, and Safe picker', () => {
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');
  const views = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');

  assert.match(ws, /if \(currentRoute is FileManagerRoute\.Dashboard\)[\s\S]*FileManagerTopBar\(/);
  assert.match(ws, /Search files, photos…/);
  assert.match(views, /Icons\.Outlined\.OpenInFull/);
  assert.match(views, /Icons\.Outlined\.CloseFullscreen/);
  assert.match(ws, /fun selectAll\(/);
  assert.match(ws, /FileManagerRoute\.PhotoAlbums/);
  assert.match(ws, /FileManagerRoute\.AlbumPhotos/);
  assert.match(ws, /FileManagerRoute\.CategoryList/);
  assert.match(ws, /FileManagerRoute\.FolderBrowser/);
  assert.match(ws, /FileManagerRoute\.Tags/);
  assert.match(ws, /FileManagerRoute\.PrivateSafe/);
  assert.match(ws, /FileManagerRoute\.Trash/);
  assert.match(ws, /FileManagerRoute\.SearchResults/);
  assert.match(ws, /PendingFolderAction\.Copy/);
  assert.match(ws, /PendingFolderAction\.Move/);
  assert.match(ws, /PendingFolderAction\.Compress/);
  assert.match(ws, /openFileWithSystem\(/);
  assert.match(ws, /CompressDestinationChoiceDialog\(/);
  assert.match(ws, /TagAssignmentDialog\(/);
  assert.match(ws, /AddToSafePickerDialog\(/);
});

test('Maximize dashboard lays out WhatsApp, Tags, Download, Trash vertically and styles 6 boxes with Total Files header', () => {
  const dash = read('app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt');

  assert.match(dash, /text = "Total Files"/);
  assert.match(dash, /testTag\("fm_categories_grid"\)/);
  assert.match(dash, /if \(isMaximized\)/);
  assert.match(dash, /testTag\("fm_vertical_quick_list"\)/);
  assert.match(dash, /VerticalQuickOptionRow/);
  assert.match(dash, /RoundedQuickOptionPill/);
});

test('Private Safe enforces PIN authentication and AES-256-GCM encrypted file containers', () => {
  const vaultSec = read('app/src/main/java/com/example/core/filemanager/PrivateVaultSecurity.kt');
  const pinUi = read('app/src/main/java/com/example/ui/filemanager/PrivateSafePinUi.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');

  assert.match(vaultSec, /PBKDF2WithHmacSHA256/);
  assert.match(vaultSec, /AES\/GCM\/NoPadding/);
  assert.match(vaultSec, /AndroidKeyStore/);
  assert.match(vaultSec, /VAULT_EXTENSION = "\.fcenc"/);

  assert.match(pinUi, /fun SafePinLockView\(/);
  assert.match(pinUi, /fun ChangeSafePinDialog\(/);
  assert.match(repo, /vaultCrypto\.encryptToVault\(/);
  assert.match(repo, /vaultCrypto\.decryptToDestination\(/);
  assert.match(repo, /migrateLegacyPlainVaultItems\(/);
  assert.match(ws, /isVaultUnlocked = false/);
  assert.match(ws, /PrivateSafeVaultView\(/);
});

test('Enhanced Search supports type filters, sort order, recent searches, and Show in folder actions', () => {
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const searchEngine = read('app/src/main/java/com/example/core/search/FileSearchEngine.kt');
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');

  assert.match(folderViews, /SearchTypeFilter\.entries/);
  assert.match(folderViews, /SearchSortOption\.entries/);
  assert.match(folderViews, /FileSearchEngine\.findTokenHighlightRanges/);
  assert.match(folderViews, /Icons\.Default\.ChevronRight/);
  assert.match(searchEngine, /PathGuard\.isRestrictedAndroidSubtree/);
  assert.match(searchEngine, /TrashVaultPolicy\.isTrashPath/);
  assert.match(repo, /fun loadRecentSearchQueries\(/);
  assert.match(ws, /testTag\("fm_search_filter_button"\)/);
  assert.match(ws, /showHiddenFiles/);
});

test('Google Files icons, centered maximized 6-card alignment, and scrollable device storage below Trash', () => {
  const icon = read('app/src/main/java/com/example/ui/component/RealisticFileIcon.kt');
  const dash = read('app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt');

  assert.match(icon, /DocIconVisualKind\.APK/);
  assert.match(icon, /drawCircle\(/);
  assert.match(dash, /GoogleFilesCategoryIcon/);
  assert.match(dash, /softWrap = false/);
  assert.match(dash, /if \(!isMaximized\)/);
  assert.match(dash, /if \(isMaximized\)[\s\S]*fm_vertical_quick_list[\s\S]*InteractiveStorageDashboardCard/);
});

test('DashboardSnapshot caching avoids full recalculation on every open', () => {
  const models = read('app/src/main/java/com/example/ui/filemanager/FileManagerModels.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const session = read('app/src/main/java/com/example/ui/filemanager/FileManagerSession.kt');
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');

  assert.match(models, /data class DashboardSnapshot/);
  assert.match(models, /DEFAULT_TTL_MS = 45_000L/);
  assert.match(repo, /StorageStatsManager/);
  assert.match(repo, /fun getCachedDashboardSnapshot\(/);
  assert.match(repo, /suspend fun refreshDashboardSnapshot\(forceRefresh: Boolean = false\)/);
  assert.match(repo, /categoryEngine\.refreshIfNeeded\(/);
  assert.match(session, /repository\.getCachedDashboardSnapshot\(\)/);
  assert.match(ws, /repository\.refreshDashboardSnapshot\(/);
});

test('Private Safe handles PIN hashing off main thread and avoids illegal Compose non-local return', () => {
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const pinUi = read('app/src/main/java/com/example/ui/filemanager/PrivateSafePinUi.kt');
  const vaultSec = read('app/src/main/java/com/example/core/filemanager/PrivateVaultSecurity.kt');

  assert.doesNotMatch(folderViews, /return@Column/);
  assert.match(pinUi, /Dispatchers\.Default/);
  assert.match(pinUi, /isBusy/);
  assert.match(vaultSec, /val wrappedNewKey = runCatching \{[\s\S]*wrapCipher/);
});

test('Properties panel slides from bottom with grouped metadata fields and stays inside minimized sidebar drawer', () => {
  const props = read('app/src/main/java/com/example/ui/component/FilePropertiesBottomSheet.kt');
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');

  assert.match(props, /fun FilePropertiesOverlayPanel\(/);
  assert.match(props, /Alignment\.BottomCenter/);
  assert.match(props, /initialOffsetY = \{ it \}/);
  assert.match(props, /text = fileEntity\.name/);
  assert.match(props, /PropertiesSectionBox\(title = "General"\)/);
  assert.match(props, /label = "Type"/);
  assert.match(props, /label = "Size"/);
  assert.match(props, /label = "Modified"/);
  assert.match(props, /PropertiesSectionBox\(title = "Location"\)/);
  assert.doesNotMatch(props, /factLabel = "Pages"/);
  assert.match(ws, /FilePropertiesOverlayPanel\(/);
});

test('APKs category defaults to Not Installed tab with Installed tab and scoped manifest query', () => {
  const manifest = read('app/src/main/AndroidManifest.xml');
  const models = read('app/src/main/java/com/example/ui/filemanager/FileManagerModels.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');

  assert.match(manifest, /<queries>[\s\S]*android\.intent\.action\.MAIN[\s\S]*<\/queries>/);
  assert.doesNotMatch(manifest, /QUERY_ALL_PACKAGES/);
  assert.match(models, /enum class ApkInstallTab/);
  assert.match(repo, /fun partitionApkEntries\(/);
  assert.match(folderViews, /ApkInstallTab\.NOT_INSTALLED/);
  assert.match(folderViews, /testTag\(tag\)/);
  assert.match(folderViews, /fm_apk_tab_not_installed/);
  assert.match(folderViews, /fm_apk_tab_installed/);
});

test('Drag multi-select, cross-app drag-and-drop, and outside-tap floating paste toolbar dismissal are wired', () => {
  const drag = read('app/src/main/java/com/example/ui/filemanager/FileDragSelectionAndDrop.kt');
  const dismiss = read('app/src/main/java/com/example/ui/component/TextToolbarOutsideDismiss.kt');
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');
  const home = read('app/src/main/java/com/example/ui/screens/HomeScreen.kt');
  const search = read('app/src/main/java/com/example/ui/screens/SearchScreen.kt');

  assert.match(drag, /View\.DRAG_FLAG_GLOBAL or View\.DRAG_FLAG_GLOBAL_URI_READ/);
  assert.match(drag, /FileProvider\.getUriForFile/);
  assert.match(drag, /HapticFeedbackType\.LongPress/);
  assert.match(drag, /HapticFeedbackType\.TextHandleMove/);
  assert.match(dismiss, /LocalTextToolbar\.current/);
  assert.match(dismiss, /textToolbar\.hide\(\)/);
  assert.match(dismiss, /PointerEventPass\.Initial/);
  assert.match(ws, /dismissTextToolbarOnOutsideTap/);
  assert.match(home, /dismissTextToolbarOnOutsideTap/);
  assert.match(search, /dismissTextToolbarOnOutsideTap/);
});

test('Selection ribbon has Share, Tag, Move, Delete, conditional More menu, Editable Tags, ChevronRight rows, and Recents route restore', () => {
  const dialogs = read('app/src/main/java/com/example/ui/filemanager/FileManagerDialogs.kt');
  const models = read('app/src/main/java/com/example/ui/filemanager/FileManagerModels.kt');
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const browserViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const vm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  const mainAct = read('app/src/main/java/com/example/MainActivity.kt');
  const home = read('app/src/main/java/com/example/ui/screens/HomeScreen.kt');

  assert.match(dialogs, /label = "Share"/);
  assert.match(dialogs, /label = "Tag"/);
  assert.match(dialogs, /label = "Move"/);
  assert.match(dialogs, /label = "Delete"/);
  assert.match(dialogs, /label = "More"/);
  assert.match(dialogs, /computeSelectionMoreMenuPolicy\(selectedFiles\)/);
  assert.match(dialogs, /if \(menuPolicy\.showRename\)/);
  assert.match(dialogs, /if \(menuPolicy\.showOpenWith\)/);
  assert.match(dialogs, /if \(menuPolicy\.showProperties\)/);
  assert.match(dialogs, /"Compress to parent folder"/);
  assert.match(dialogs, /"Select folder"/);

  assert.match(models, /Important[\s\S]*Work[\s\S]*Study/);
  assert.match(folderViews, /fun TagsBrowserView\(/);
  assert.match(folderViews, /"Add files to Safe"/);
  assert.match(browserViews, /Icons\.Default\.ChevronRight/);
  assert.match(folderViews, /Icons\.Default\.ChevronRight/);

  assert.match(vm, /fun saveLastAppRoute\(/);
  assert.match(vm, /fun getLastRestorableAppRoute\(/);
  assert.match(vm, /fun restoreLastPreviewedFileIfNeeded\(/);
  assert.match(mainAct, /OnDestinationChangedListener/);
  assert.match(mainAct, /getLastRestorableAppRoute\(\)/);
  assert.match(home, /viewModel\.homeDrawerTab\.collectAsState\(\)/);
});

test('Selection ribbon adapts light/dark surface with high-contrast icons/text and tooltips, sort defaults A-Z and persists, MS Office/Adobe icons and media thumbnails are wired', () => {
  const dialogs = read('app/src/main/java/com/example/ui/filemanager/FileManagerDialogs.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const session = read('app/src/main/java/com/example/ui/filemanager/FileManagerSession.kt');
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');
  const iconFile = read('app/src/main/java/com/example/ui/component/RealisticFileIcon.kt');
  const thumbFile = read('app/src/main/java/com/example/ui/component/MediaThumbnailOrIcon.kt');
  const fetchers = read('app/src/main/java/com/example/utils/CoilThumbnailFetchers.kt');
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const home = read('app/src/main/java/com/example/ui/screens/HomeScreen.kt');
  const allFiles = read('app/src/main/java/com/example/ui/screens/AllFilesScreen.kt');
  const search = read('app/src/main/java/com/example/ui/screens/SearchScreen.kt');

  assert.match(dialogs, /val barBg = if \(isDark\) ClaudeDarkSurface else Color\.White/);
  assert.match(dialogs, /val activeTint = if \(isDark\) ClaudeDarkText else Color\(0xFF1C1B1F\)/);
  assert.match(dialogs, /TooltipBox\(/);
  assert.match(dialogs, /PlainTooltip\(/);

  assert.match(repo, /fun loadSortOption\(\): FileSortOption/);
  assert.match(repo, /fun saveSortOption\(sort: FileSortOption\)/);
  assert.match(repo, /FileSortOption\.NAME_ASC/);
  assert.match(session, /repository\.loadSortOption\(\)/);
  assert.match(ws, /repository\.saveSortOption\(/);

  assert.match(iconFile, /ADOBE_PDF/);
  assert.match(iconFile, /ADOBE_PSD/);
  assert.match(iconFile, /ADOBE_AI/);
  assert.match(iconFile, /RAW_DNG/);
  assert.match(iconFile, /drawCenteredMonogram\("W"/);
  assert.match(iconFile, /drawCenteredMonogram\("X"/);
  assert.match(iconFile, /drawCenteredMonogram\("P"/);

  assert.match(thumbFile, /fun MediaThumbnailOrIcon\(/);
  assert.match(thumbFile, /MediaThumbKind\.AUDIO/);
  assert.match(thumbFile, /ThumbnailFallbackPolicy/);
  assert.match(fetchers, /embeddedPicture/);
  assert.match(folderViews, /MediaThumbnailOrIcon\(/);
  assert.match(home, /MediaThumbnailOrIcon\(/);
  assert.match(allFiles, /MediaThumbnailOrIcon\(/);
  assert.match(search, /MediaThumbnailOrIcon\(/);
});


