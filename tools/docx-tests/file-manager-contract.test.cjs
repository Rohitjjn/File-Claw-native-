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

test('FileManagerDashboard wraps 6 categories in orange box, shows rounded quick pills, and pins interactive storage card', () => {
  const dash = read('app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt');

  assert.match(dash, /testTag\("fm_categories_orange_box"\)/);
  assert.match(dash, /FileManagerCategory\.PHOTOS/);
  assert.match(dash, /FileManagerCategory\.VIDEOS/);
  assert.match(dash, /FileManagerCategory\.AUDIO/);
  assert.match(dash, /FileManagerCategory\.DOCUMENTS/);
  assert.match(dash, /FileManagerCategory\.APKS/);
  assert.match(dash, /FileManagerCategory\.ARCHIVES/);
  assert.match(dash, /categories\.chunked\(3\)/);

  assert.match(dash, /label = "WhatsApp"/);
  assert.match(dash, /label = "Bluetooth"/);
  assert.match(dash, /label = "Download"/);
  assert.match(dash, /label = "Trash"/);
  assert.doesNotMatch(dash, /text = "Sources"/);

  assert.match(dash, /text = "Device Storage"/);
  assert.match(dash, /clickable\(onClick = onOpenInternalStorage\)/);
  assert.match(dash, /testTag\("fm_storage_details_button"\)/);
  assert.match(dash, /testTag\("fm_pill_safe"\)/);
});

test('FileManagerSubHeader centers title, shows Select All only when selected, and puts options inside 3-dot menu', () => {
  const views = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');

  assert.match(views, /val showSelectionHeader = isSelectionMode && selectedCount > 0/);
  assert.match(views, /Alignment\.CenterStart/);
  assert.match(views, /Alignment\.Center\)/);
  assert.match(views, /Alignment\.CenterEnd/);
  assert.match(views, /if \(showSelectionHeader\)[\s\S]*fm_select_all_button/);
  assert.match(views, /fm_header_more_button/);
  assert.match(views, /HapticFeedbackType\.LongPress/);
  assert.match(folderViews, /HapticFeedbackType\.LongPress/);
});

test('FileManagerWorkspace provides search bar, compact maximize toggle, albums, videos, folders, and CRUD actions', () => {
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');

  assert.match(ws, /Search files, photos\.\.\./);
  assert.match(ws, /Icons\.Outlined\.OpenInFull/);
  assert.match(ws, /Icons\.Outlined\.CloseFullscreen/);
  assert.match(ws, /fun selectAll\(/);
  assert.match(ws, /FileManagerRoute\.PhotoAlbums/);
  assert.match(ws, /FileManagerRoute\.AlbumPhotos/);
  assert.match(ws, /FileManagerRoute\.CategoryList/);
  assert.match(ws, /FileManagerRoute\.FolderBrowser/);
  assert.match(ws, /FileManagerRoute\.PrivateSafe/);
  assert.match(ws, /FileManagerRoute\.Trash/);
  assert.match(ws, /FileManagerRoute\.SearchResults/);
  assert.match(ws, /BrowserFileAction\.COPY/);
  assert.match(ws, /BrowserFileAction\.MOVE/);
  assert.match(ws, /BrowserFileAction\.RENAME/);
  assert.match(ws, /BrowserFileAction\.DELETE/);
  assert.match(ws, /BrowserFileAction\.MOVE_TO_SAFE/);
  assert.match(ws, /BrowserFileAction\.RESTORE/);
  assert.match(ws, /BrowserFileAction\.OPEN_FOLDER/);
});

test('Maximize dashboard lays out WhatsApp, Bluetooth, Download, Trash vertically and styles 6 boxes with Library framing', () => {
  const dash = read('app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt');

  assert.match(dash, /text = "Library"/);
  assert.match(dash, /FontFamily\.Serif/);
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
  const ws = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');

  assert.match(folderViews, /SearchTypeFilter\.entries/);
  assert.match(folderViews, /SearchSortOption\.entries/);
  assert.match(folderViews, /FileSearchRanker\.firstMatchRange/);
  assert.match(folderViews, /BrowserFileAction\.OPEN_FOLDER/);
  assert.match(folderViews, /Text\("Show in folder"\)/);
  assert.match(repo, /isProtectedInternal/);
  assert.match(repo, /fun loadRecentSearchQueries\(/);
  assert.match(ws, /testTag\("fm_search_filter_button"\)/);
  assert.match(ws, /showHiddenFiles/);
});
