const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');
const exists = (rel) => fs.existsSync(path.join(ROOT, rel));

test('Package A: video seek performs local-only drag preview, tap-to-seek, and single exact release seek', () => {
  const overlays = read('app/src/main/java/com/example/ui/video/VideoOverlays.kt');
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  const vm = read('app/src/main/java/com/example/viewmodel/VideoPlayerViewModel.kt');
  const policy = read('app/src/main/java/com/example/core/video/VideoScrubPolicy.kt');

  assert.doesNotMatch(ctrl, /fun seekPreview\(/);
  assert.doesNotMatch(vm, /fun seekPreview\(/);
  assert.doesNotMatch(screen, /seekPreview\(/);
  assert.match(policy, /fun resolveTapSeekPositionMs\(/);
  assert.match(policy, /fun resolveReleaseSeekTarget\(/);
  assert.doesNotMatch(overlays, /detectTapGestures/);
  assert.match(overlays, /latestDragRef/);
  assert.match(ctrl, /SeekParameters\.EXACT/);
  assert.match(ctrl, /player\.playWhenReady = shouldResume/);
});

test('Package B: video 3-dot popup has flat 0dp outer corners and speed entry opens straight-corner VideoSpeedSheet', () => {
  const menus = read('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt');
  const speed = read('app/src/main/java/com/example/core/video/PlaybackSpeedPolicy.kt');

  assert.match(menus, /surfaceTint = Color\.Transparent/);
  assert.match(menus, /\.clip\(RectangleShape\)/);
  assert.match(menus, /RoundedCornerShape\(0\.dp\)/);
  assert.match(menus, /video_speed_entry/);
  assert.match(menus, /fun VideoSpeedSheet\(/);
  assert.doesNotMatch(menus, /video_speed_default_label/);
  assert.doesNotMatch(menus, /1x DEFAULT/);
  assert.match(speed, /3\.0f/);
  assert.match(speed, /fun secondaryLabel\(/);
});

test('Package C: audio player sheets adapt dynamically to landscape height (logo badge removed in Round 30)', () => {
  assert.ok(exists('app/src/main/java/com/example/core/audio/EditorialSheetHeightPolicy.kt'));
  const sheets = read('app/src/main/java/com/example/ui/player/PlayerSheetsAndModals.kt');
  const playerScreen = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');

  assert.match(sheets, /EditorialSheetHeightPolicy\.computeSheetMaxHeightDp/);
  assert.match(sheets, /EditorialSheetHeightPolicy\.computeModalMaxHeightDp/);
  assert.doesNotMatch(sheets, /\.heightIn\(max = 390\.dp\)/);
  assert.doesNotMatch(sheets, /\.heightIn\(max = if \(maxHeightFraction < 1f\) 620\.dp else 720\.dp\)/);
  assert.doesNotMatch(playerScreen, /player_logo_badge/);
});

test('Package D: audio & video restoration guards against 0ms overwrites, prefers live session, and avoids recomposition loops', () => {
  const audioCtrl = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  const videoCtrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  const videoPolicy = read('app/src/main/java/com/example/core/video/VideoRestorePolicy.kt');
  const videoScreen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');

  assert.match(audioCtrl, /liveMediaId/);
  assert.match(audioCtrl, /allowZeroOverwrite/);
  assert.match(videoPolicy, /fun shouldSavePositionNow\(/);
  assert.match(videoCtrl, /VideoRestorePolicy\.shouldSavePositionNow\(/);
  assert.match(videoCtrl, /pendingResumeApplySeek/);
  assert.doesNotMatch(videoScreen, /update = \{ view ->[\s\S]{0,160}restorePlaybackIfNeeded/);
});

test('Package E: strict modified-date sorting removes arrival override and restricts album sort to Date ↓/Date ↑', () => {
  assert.ok(exists('app/src/main/java/com/example/core/filemanager/FileSortPolicy.kt'));
  const sortPolicy = read('app/src/main/java/com/example/core/filemanager/FileSortPolicy.kt');
  const paging = read('app/src/main/java/com/example/data/filemanager/MediaStorePagingSource.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const browserViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const workspace = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');
  const fsBrowser = read('app/src/main/java/com/example/data/filemanager/FileSystemBrowser.kt');

  assert.match(sortPolicy, /fun mediaStoreSecondsToMs\(/);
  assert.match(sortPolicy, /fun allowedSortOptionsForAlbum\(/);
  assert.match(paging, /FileSortPolicy\.mediaStoreSecondsToMs\(modSec\)/);
  assert.match(paging, /FileSortPolicy\.sortMediaEntries/);
  assert.match(paging, /\$sortColumn \$dir, \$idCol \$dir/);
  assert.doesNotMatch(paging, /if \(sortOption == FileSortOption\.DATE_DESC && useArrivalOrdering\)/);
  assert.match(fsBrowser, /FileSortPolicy\.sortFileItems/);
  assert.match(repo, /shouldMigrateLegacyArrivalPreference/);
  assert.doesNotMatch(browserViews, /fm_sort_arrival_toggle/);
  assert.match(browserViews, /allowedSortOptions:/);
  assert.match(workspace, /FileSortPolicy\.allowedSortOptionsForAlbum\(\)/);
  assert.match(workspace, /FileSortPolicy\.normalizeAlbumSortOption\(/);
});
