const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');

function read(rel) {
  return fs.readFileSync(path.join(ROOT, rel), 'utf8');
}

function walkKt(dirRel) {
  const start = path.join(ROOT, dirRel);
  if (!fs.existsSync(start)) return [];
  const results = [];
  for (const entry of fs.readdirSync(start, { withFileTypes: true })) {
    const abs = path.join(start, entry.name);
    const rel = path.relative(ROOT, abs).replace(/\\/g, '/');
    if (entry.isDirectory()) {
      results.push(...walkKt(rel));
    } else if (rel.endsWith('.kt')) {
      results.push(rel);
    }
  }
  return results;
}

test('pauseForScreenExit exists in controller and viewmodel and is called in handleBack and onDispose', () => {
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  const vm = read('app/src/main/java/com/example/viewmodel/VideoPlayerViewModel.kt');
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.match(ctrl, /fun pauseForScreenExit\(\)/);
  assert.match(vm, /fun pauseForScreenExit\(\)/);
  const calls = screen.match(/pauseForScreenExit\(\)/g) || [];
  assert.ok(calls.length >= 2, `Expected >=2 pauseForScreenExit() calls in screen, found ${calls.length}`);
  assert.match(screen, /onDispose\s*\{[\s\S]{0,180}pauseForScreenExit\(\)/);
});

test('VideoPlaybackController sets handleAudioFocus = false and keeps manual requestAudioFocus owner', () => {
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  const focusFlags = ctrl.match(/handleAudioFocus\s*=\s*(?:\*\/\s*)?false/g) || [];
  assert.equal(focusFlags.length, 1, 'Expected exactly one handleAudioFocus = false');
  assert.equal(/handleAudioFocus\s*=\s*(?:\*\/\s*)?true/.test(ctrl), false, 'Must not enable ExoPlayer internal focus');
  assert.match(ctrl, /private fun requestAudioFocus\(\)/);
  assert.match(ctrl, /VideoFocusPolicy\.shouldAutoResume/);
  assert.match(ctrl, /player\?\.play\(\)/);
});

test('MainActivity wires onUserLeaveHint to VideoPipController and removes dead activeVideoPath', () => {
  const mainAct = read('app/src/main/java/com/example/MainActivity.kt');
  assert.match(mainAct, /override fun onUserLeaveHint\(\)/);
  assert.match(mainAct, /VideoPipController\.enter/);
  assert.equal(mainAct.includes('activeVideoPath'), false, 'activeVideoPath dead state must be removed');
});

test('EditorialVideoPlayerScreen removes dead LaunchedEffect(initialVideoPath)', () => {
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.equal(screen.includes('initialVideoPath'), false, 'Dead initialVideoPath param must be removed');
});

test('VideoPipController configures RemoteActions with setActions and immutable PendingIntents', () => {
  const pip = read('app/src/main/java/com/example/core/video/VideoPipController.kt');
  assert.match(pip, /\.setActions\(actions\)/);
  assert.match(pip, /FLAG_IMMUTABLE/);
  assert.match(pip, /setPictureInPictureParams/);
});

test('VIDEO_PIP_PLAY_PAUSE action constant is defined and handled in MainActivity receiver', () => {
  const policy = read('app/src/main/java/com/example/core/video/VideoPipActionPolicy.kt');
  const mainAct = read('app/src/main/java/com/example/MainActivity.kt');
  assert.match(policy, /VIDEO_PIP_PLAY_PAUSE/);
  assert.match(mainAct, /ACTION_PLAY_PAUSE/);
  assert.match(mainAct, /RECEIVER_NOT_EXPORTED/);
});

test('EditorialVideoPlayerScreen syncs PiP params and uses WindowInsetsControllerCompat immersive bars', () => {
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.match(screen, /VideoPipController\.updateParams/);
  assert.match(screen, /WindowInsetsControllerCompat/);
  assert.match(screen, /BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE/);
  assert.match(screen, /"video_immersive_container"/);
});

test('VideoPlaybackController uses explicit DefaultLoadControl, exact slider seek, and ticker dedupe', () => {
  const ctrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  assert.match(ctrl, /DefaultLoadControl\.Builder\(\)/);
  assert.match(ctrl, /SeekParameters\.EXACT/);
  assert.match(ctrl, /SeekParameters\.DEFAULT/);
  assert.match(ctrl, /VideoTickerPolicy\.shouldEmit/);
});

test('VideoQueueRepository caches duration probes in a bounded LRU map', () => {
  const repo = read('app/src/main/java/com/example/core/video/VideoQueueRepository.kt');
  assert.match(repo, /LinkedHashMap/);
  assert.match(repo, /VideoProbeCachePolicy\.MAX_CACHE_ENTRIES/);
  assert.match(repo, /VideoProbeCachePolicy\.shouldProbe/);
});

test('auto-PiP toggle testTag and video_pip_auto preference key are wired', () => {
  const sheets = read('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt');
  const policy = read('app/src/main/java/com/example/core/video/VideoPipPolicy.kt');
  assert.match(sheets, /"video_pip_auto_toggle"/);
  assert.match(policy, /"video_pip_auto"/);
});

test('VideoGestureLayer gates 2x long-press boost on active playback', () => {
  const layer = read('app/src/main/java/com/example/ui/video/VideoGestureLayer.kt');
  assert.match(layer, /if \(latestIsPlaying\)/);
});

test('all Round 24 video files stay <= 650 lines and free of orange/terracotta hex literals', () => {
  const files = [...walkKt('app/src/main/java/com/example/core/video'), ...walkKt('app/src/main/java/com/example/ui/video')];
  const bannedHex = /0xFF(D97757|CC785C|C66444|F97316|FB923C|EA580C|FF6B00|FF7A00)/i;
  for (const rel of files) {
    const src = read(rel);
    const lines = src.split('\n').length;
    assert.ok(lines <= 650, `${rel} exceeds 650 lines (${lines})`);
    assert.equal(bannedHex.test(src), false, `Found banned orange/terracotta hex in ${rel}`);
  }
});

test('EditorialVideoPlayerScreen enables keepContentOnPlayerReset for smooth PiP transitions', () => {
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.match(screen, /setKeepContentOnPlayerReset\(true\)/);
});
