const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

test('Round 30 A: simplified sort menus wired across categories, folders, and trash (retaining Time to deletion)', () => {
  const policy = read('app/src/main/java/com/example/core/filemanager/FileSortPolicy.kt');
  const browserViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const workspace = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');
  const models = read('app/src/main/java/com/example/ui/filemanager/FileManagerModels.kt');

  assert.match(policy, /fun allowedSortOptionsForCategory\(\)/);
  assert.match(policy, /fun allowedSortOptionsForFolders\(\)/);
  assert.match(policy, /fun allowedSortOptionsForTrash\(\)/);
  assert.match(policy, /TrashSortOption\.TIME_TO_DELETION/);
  assert.match(browserViews, /allowedTrashSortOptions\.forEach/);
  assert.doesNotMatch(browserViews, /TrashSortOption\.entries\.forEach/);
  assert.match(browserViews, /allowedSortOptions = com\.example\.core\.filemanager\.FileSortPolicy\.allowedSortOptionsForCategory\(\)/);
  assert.match(folderViews, /allowedSortOptionsForFolders\(\)/);
  assert.match(folderViews, /allowedTrashSortOptions = com\.example\.core\.filemanager\.FileSortPolicy\.allowedSortOptionsForTrash\(\)/);
  assert.match(workspace, /normalizeTrashSortOption/);
  assert.match(workspace, /normalizeCategorySortOption/);
  assert.match(workspace, /normalizeFolderSortOption/);
  assert.match(models, /fun resolveDefaultFolderSort\([\s\S]{0,60}isRootStorage: Boolean\): FileSortOption =\s*FileSortOption\.NAME_ASC/);
});

test('Round 30 B: versioned legacy sort migration and case-insensitive NAME_ASC SQL collation', () => {
  const policy = read('app/src/main/java/com/example/core/filemanager/FileSortPolicy.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const paging = read('app/src/main/java/com/example/data/filemanager/MediaStorePagingSource.kt');

  assert.match(policy, /const val SORT_PREFS_SCHEMA_VERSION = 30/);
  assert.match(repo, /KEY_SORT_PREFS_VERSION/);
  assert.match(repo, /migrateLegacySortPrefsIfNeeded\(\)/);
  assert.match(paging, /COLLATE NOCASE/);
  assert.match(paging, /QUERY_ARG_SORT_COLLATION/);
});

test('Round 30 C: video slider removes competing parent detectTapGestures and keeps idle drag ref synced', () => {
  const overlays = read('app/src/main/java/com/example/ui/video/VideoOverlays.kt');
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');

  assert.doesNotMatch(overlays, /detectTapGestures/);
  assert.match(overlays, /testTag\("video_seek_slider"\)/);
  assert.match(overlays, /if \(!isLocalDragging && pendingCommitMs == null\)/);
  assert.match(overlays, /latestDragRef\[0\] = clampedPos/);
  assert.match(ctrl, /SeekParameters\.EXACT/);
});

test('Round 30 D: VideoOverflowMenuPopup removes SubcomposeLayout BoxWithConstraints from DropdownMenu', () => {
  const menus = read('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt');
  const popupStart = menus.indexOf('fun VideoOverflowMenuPopup(');
  const popupEnd = menus.indexOf('private fun MenuSectionLabel(');
  assert.ok(popupStart >= 0 && popupEnd > popupStart);
  const popupBody = menus.slice(popupStart, popupEnd);

  assert.doesNotMatch(menus, /BoxWithConstraints/);
  assert.doesNotMatch(popupBody, /LazyColumn|LazyRow|TabRow|SubcomposeLayout/);
  assert.match(popupBody, /1x DEFAULT/);
  assert.match(popupBody, /video_speed_default_label/);
  assert.match(popupBody, /video_menu_popup/);
});

test('Round 30 E: EditorialMusicPlayerScreen removes player_logo_badge while preserving header controls', () => {
  const playerScreen = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');

  assert.doesNotMatch(playerScreen, /player_logo_badge/);
  assert.doesNotMatch(playerScreen, /ic_launcher_foreground/);
  assert.doesNotMatch(playerScreen, /import androidx\.compose\.foundation\.Image/);
  assert.doesNotMatch(playerScreen, /import androidx\.compose\.ui\.res\.painterResource/);
  assert.match(playerScreen, /testTag = "player_back"/);
  assert.match(playerScreen, /testTag = "player_playlist_open"/);
  assert.match(playerScreen, /testTag = "player_menu_open"/);
});
