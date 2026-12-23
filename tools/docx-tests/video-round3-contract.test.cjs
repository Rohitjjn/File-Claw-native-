const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');
const exists = (rel) => fs.existsSync(path.join(ROOT, rel));

function walkKt(dirRel) {
  const start = path.join(ROOT, dirRel);
  if (!fs.existsSync(start)) return [];
  const results = [];
  for (const entry of fs.readdirSync(start, { withFileTypes: true })) {
    const abs = path.join(start, entry.name);
    const rel = path.relative(ROOT, abs).replace(/\\/g, '/');
    if (entry.isDirectory()) results.push(...walkKt(rel));
    else if (rel.endsWith('.kt')) results.push(rel);
  }
  return results;
}

test('ImmersivePolicy hides navigation bars only and keeps status bar visible', () => {
  const policy = read('app/src/main/java/com/example/core/video/ImmersivePolicy.kt');
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.match(policy, /fun decideHiddenInsets\(/);
  assert.match(policy, /NAVIGATION_BARS_ONLY/);
  assert.match(screen, /hide\(WindowInsetsCompat\.Type\.navigationBars\(\)\)/);
  assert.match(screen, /isAppearanceLightStatusBars = false/);
  assert.equal(/\.hide\(WindowInsetsCompat\.Type\.systemBars\(\)\)/.test(screen), false, 'Must never hide systemBars()');
});

test('VideoOverlays bottom bar renders exactly 5 transport buttons including video_track_pick and video_next', () => {
  const src = read('app/src/main/java/com/example/ui/video/VideoOverlays.kt');
  for (const tag of ['video_track_pick', 'video_prev', 'video_play_pause', 'video_next', 'video_orientation_toggle']) {
    assert.ok(src.includes(`"${tag}"`), `Missing bottom transport tag: ${tag}`);
  }
  assert.match(src, /"video_scrub_tooltip"/);
});

test('VideoGestureRail renders mirrored vertical rails for brightness (right) and volume (left)', () => {
  const policy = read('app/src/main/java/com/example/core/video/VideoGestureRailPolicy.kt');
  const overlays = read('app/src/main/java/com/example/ui/video/VideoOverlays.kt');
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.match(policy, /if \(isBrightness\) RailSide\.RIGHT else RailSide\.LEFT/);
  assert.match(overlays, /"video_brightness_rail"/);
  assert.match(overlays, /"video_volume_rail"/);
  assert.match(screen, /isBrightness = true[\s\S]{0,160}Alignment\.CenterEnd/);
  assert.match(screen, /isBrightness = false[\s\S]{0,160}Alignment\.CenterStart/);
});

test('VideoQueueRepository replaces loadSiblingQueue with MediaStore device-wide loadDeviceVideoQueue', () => {
  const repo = read('app/src/main/java/com/example/core/video/VideoQueueRepository.kt');
  assert.equal(repo.includes('loadSiblingQueue'), false, 'loadSiblingQueue must be replaced');
  assert.match(repo, /fun loadDeviceVideoQueue\(/);
  assert.match(repo, /MediaStore\.Video\.Media\.EXTERNAL_CONTENT_URI/);
  assert.match(repo, /val contentUri: String/);
  assert.match(repo, /VideoDeviceQueueOrderPolicy\.sort\(/);
});

test('VideoMultiTapSeekPolicy handles cumulative multi-tap seek from first tap position', () => {
  const policy = read('app/src/main/java/com/example/core/video/VideoMultiTapSeekPolicy.kt');
  const layer = read('app/src/main/java/com/example/ui/video/VideoGestureLayer.kt');
  assert.match(policy, /TAP_WINDOW_MS = 260L/);
  assert.match(policy, /BASE_STEP_MS = 10_000L/);
  assert.match(policy, /MAX_CUMULATIVE_MS = 60_000L/);
  assert.match(policy, /state\.basePositionMs \+ signedDelta/);
  assert.match(layer, /VideoMultiTapSeekPolicy\.onTap\(/);
});

test('VideoOverflowMenuPopup replaces bottom sheet with anchored DropdownMenu including Share, Properties, Delete', () => {
  const sheets = read('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt');
  assert.equal(sheets.includes('fun VideoOverflowMenuSheet'), false, 'VideoOverflowMenuSheet must be replaced');
  assert.match(sheets, /fun VideoOverflowMenuPopup\(/);
  assert.match(sheets, /DropdownMenu\(/);
  assert.match(sheets, /"video_menu_popup"/);
  assert.match(sheets, /Text\("Share"/);
  assert.match(sheets, /Text\("Properties"/);
  assert.match(sheets, /Text\("Delete"/);
});

test('VideoTrackPickerSheet combines Audio tracks and Subtitles in one sheet', () => {
  const sheets = read('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt');
  assert.match(sheets, /AUDIO TRACKS/);
  assert.match(sheets, /SUBTITLES/);
  assert.match(sheets, /onSelectAudio:/);
  assert.match(sheets, /onSelectSubtitle:/);
});

test('VideoPlaylistSheet renders thumbnails via MediaThumbnailOrIcon, watch-progress bars, and per-row 3-dot menus', () => {
  const playlist = read('app/src/main/java/com/example/ui/video/VideoPlaylistSheet.kt');
  assert.match(playlist, /MediaThumbnailOrIcon\(/);
  assert.match(playlist, /"video_row_progress_\$index"/);
  assert.match(playlist, /"video_row_menu_\$index"/);
  assert.match(playlist, /Play now/);
  assert.match(playlist, /Play next/);
  assert.match(playlist, /Add to queue end/);
  assert.match(playlist, /Delete/);
});

test('VideoPlaybackController saves position before switching videos and always checks resume', () => {
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  assert.match(ctrl, /existing != null && existing\.path != path\) saveCurrentPositionNow\(\)/);
  assert.match(ctrl, /loadItem\(initial, checkResume = true(?:, autoPlay = true)?\)/);
  assert.match(ctrl, /loadItem\(items\[index\], checkResume = true\)/);
});

test('VideoRestorePolicy and restorePlaybackIfNeeded are wired to ON_RESUME without recomposition spam in AndroidView update', () => {
  assert.ok(exists('app/src/main/java/com/example/core/video/VideoRestorePolicy.kt'));
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.match(ctrl, /fun restorePlaybackIfNeeded\(/);
  assert.match(screen, /Lifecycle\.Event\.ON_RESUME -> videoPlayerViewModel\.restorePlaybackIfNeeded/);
  assert.doesNotMatch(screen, /update = \{ view ->[\s\S]{0,160}restorePlaybackIfNeeded/);
});

test('VideoScrubPolicy and exact-on-release finishScrubbing are wired with ticker gating and no mid-drag seekPreview', () => {
  assert.ok(exists('app/src/main/java/com/example/core/video/VideoScrubPolicy.kt'));
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  const opt = read('app/src/main/java/com/example/core/video/VideoOptimizationPolicies.kt');
  assert.doesNotMatch(ctrl, /fun seekPreview\(/);
  assert.match(ctrl, /SeekParameters\.EXACT/);
  assert.match(ctrl, /isScrubbing = cur\.isScrubbing/);
  assert.match(opt, /!isScrubbing && prev != next/);
});

test('VideoQueueMutationPolicy exists and is invoked for playNext, addToQueueEnd, and trash removal', () => {
  assert.ok(exists('app/src/main/java/com/example/core/video/VideoQueueMutationPolicy.kt'));
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  assert.match(ctrl, /VideoQueueMutationPolicy\.playNext\(/);
  assert.match(ctrl, /VideoQueueMutationPolicy\.addToQueueEnd\(/);
  assert.match(ctrl, /VideoQueueMutationPolicy\.removeItem\(/);
});

test('all Round 25 video files stay <= 650 lines and zero orange hex literals', () => {
  const files = [...walkKt('app/src/main/java/com/example/core/video'), ...walkKt('app/src/main/java/com/example/ui/video')];
  const orangeRe = /0xFFE[0-9A-Fa-f]{4}|0xffe/i;
  for (const rel of files) {
    const src = read(rel);
    const lines = src.split('\n').length;
    assert.ok(lines <= 650, `${rel} exceeds 650 lines (${lines})`);
    assert.equal(orangeRe.test(src), false, `Found 0xFFE* orange hex in ${rel}`);
  }
});

test('all 7 Round 25 video JVM test files exist', () => {
  const tests = [
    'VideoMultiTapSeekPolicyTest.kt',
    'VideoScrubPolicyTest.kt',
    'VideoGestureRailPolicyTest.kt',
    'VideoQueueMutationPolicyTest.kt',
    'VideoDeviceQueueOrderPolicyTest.kt',
    'VideoRestorePolicyTest.kt',
    'ImmersivePolicyTest.kt'
  ];
  for (const name of tests) {
    assert.ok(exists(`app/src/test/java/com/example/core/video/${name}`), `Missing ${name}`);
  }
});
