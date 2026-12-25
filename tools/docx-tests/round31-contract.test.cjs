const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

test('Round 31 A: sorting contract, FILENAME_MIXED subfolder default, v31 migration, and real album open counts', () => {
  const sortPolicy = read('app/src/main/java/com/example/core/filemanager/FileSortPolicy.kt');
  const models = read('app/src/main/java/com/example/ui/filemanager/FileManagerModels.kt');
  const repo = read('app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt');
  const browserViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerBrowserViews.kt');
  const folderViews = read('app/src/main/java/com/example/ui/filemanager/FileManagerFolderAndMediaViews.kt');
  const workspace = read('app/src/main/java/com/example/ui/filemanager/FileManagerWorkspace.kt');

  assert.match(sortPolicy, /const val SORT_PREFS_SCHEMA_VERSION = 31/);
  assert.match(sortPolicy, /fun defaultSortForSubfolder\(\): FileSortOption = FileSortOption\.FILENAME_MIXED/);
  assert.match(sortPolicy, /fun allowedSortOptionsForSystemApps\(\)/);
  assert.match(models, /fun sortMostOpenedFirst\(/);
  assert.match(repo, /fm_album_open_counts_v1/);
  assert.match(repo, /editor\.remove\(KEY_SUBFOLDER_SORT_OPTION\)/);
  assert.match(browserViews, /sortMostOpenedFirst/);
  assert.match(folderViews, /allowedSortOptionsForSystemApps\(\)/);
  assert.match(workspace, /incrementAlbumOpenCount\(/);
});

test('Round 31 B: universal video MIME resolution, decoder fallback, and audio-decode mute retry', () => {
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  const registry = read('app/src/main/java/com/example/core/format/FormatRegistry.kt');

  assert.match(ctrl, /DefaultRenderersFactory\(context\)\.setEnableDecoderFallback\(true\)/);
  assert.match(ctrl, /EXTENSION_RENDERER_MODE_ON/);
  assert.match(ctrl, /VideoMimePolicy\.resolveForPath/);
  assert.match(ctrl, /setMimeType\(/);
  assert.match(ctrl, /VideoPlaybackErrorPolicy\.shouldMuteAndRetry/);
  assert.match(ctrl, /setTrackTypeDisabled\(C\.TRACK_TYPE_AUDIO, true\)/);
  assert.doesNotMatch(registry, /video\/x-other/);
  assert.doesNotMatch(registry, /audio\/x-other/);
});

test('Round 31 C & D: dead preview seek removed, speed slider removed from popup, VideoSpeedSheet added, version 1.5.0', () => {
  const scrub = read('app/src/main/java/com/example/core/video/VideoScrubPolicy.kt');
  const speed = read('app/src/main/java/com/example/core/video/PlaybackSpeedPolicy.kt');
  const menus = read('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt');
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  const gradle = read('app/build.gradle.kts');

  assert.doesNotMatch(scrub, /shouldPreviewSeek/);
  assert.doesNotMatch(speed, /snapSliderSpeed|defaultSpeedFraction|formatSpeedDisplayLabel/);
  assert.match(speed, /3\.0f/);
  assert.doesNotMatch(menus, /Slider\(|video_speed_default_label|1x DEFAULT/);
  assert.match(menus, /video_speed_entry/);
  assert.match(menus, /fun VideoSpeedSheet\(/);
  assert.match(screen, /ActiveVideoSheet\.SPEED/);
  assert.match(screen, /VideoSpeedSheet\(/);
  assert.match(gradle, /"1\.5\.0"/);
  assert.ok(ctrlLineCount('app/src/main/java/com/example/core/video/VideoPlaybackController.kt') <= 650);
  assert.ok(ctrlLineCount('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt') <= 650);
});

function ctrlLineCount(rel) {
  return read(rel).split(/\r?\n/).length;
}
