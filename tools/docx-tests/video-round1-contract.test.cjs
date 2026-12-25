const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');

function read(rel) {
  return fs.readFileSync(path.join(ROOT, rel), 'utf8');
}

function walkFiles(dirRel) {
  const start = path.join(ROOT, dirRel);
  if (!fs.existsSync(start)) return [];
  const results = [];
  for (const entry of fs.readdirSync(start, { withFileTypes: true })) {
    const abs = path.join(start, entry.name);
    const rel = path.relative(ROOT, abs).replace(/\\/g, '/');
    if (entry.isDirectory()) {
      results.push(...walkFiles(rel));
    } else {
      results.push(rel);
    }
  }
  return results;
}

test('manifest enables PiP on MainActivity', () => {
  const manifest = read('app/src/main/AndroidManifest.xml');
  assert.match(manifest, /android:supportsPictureInPicture="true"/);
});

test('media3-ui dependency is configured in version catalog and app gradle', () => {
  const toml = read('gradle/libs.versions.toml');
  const gradle = read('app/build.gradle.kts');
  assert.match(toml, /androidx-media3-ui\s*=\s*\{[^}]*name\s*=\s*"media3-ui"/);
  assert.match(gradle, /implementation\(libs\.androidx\.media3\.ui\)/);
});

test('deprecated VideoView and platform media controller strings are completely removed from main java', () => {
  const files = walkFiles('app/src/main/java').filter((f) => f.endsWith('.kt') || f.endsWith('.java'));
  const banned = ['android.widget.VideoView', 'MediaController'];
  for (const rel of files) {
    const src = read(rel);
    for (const token of banned) {
      assert.equal(src.includes(token), false, `Found banned token "${token}" in ${rel}`);
    }
  }
});

test('PlayerPlaybackService removes isInForeground and keeps session alive in stopServiceGracefully', () => {
  const svc = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.equal(svc.includes('isInForeground'), false, 'isInForeground must be deleted');
  // Round 26 Issue 5a replaced ensureMinimalForeground() with rich-first ensureForegroundWithCurrentCard().
  assert.match(svc, /override fun onStartCommand[\s\S]{0,200}ensureForegroundWithCurrentCard\(\)/);
  assert.match(svc, /COMMAND_SEEK_BACK/);
  assert.match(svc, /COMMAND_SEEK_FORWARD/);
  const stopIdx = svc.indexOf('fun stopServiceGracefully()');
  assert.ok(stopIdx !== -1, 'stopServiceGracefully must exist');
  const stopBody = svc.slice(stopIdx, stopIdx + 500);
  assert.equal(stopBody.includes('mediaSession?.release()'), false, 'stopServiceGracefully must not release mediaSession');
  assert.equal(svc.includes('exoPlayer?.release('), false, 'PlayerPlaybackService must never release exoPlayer');
});

test('PlaybackNotificationProvider logs media notification posted', () => {
  const provider = read('app/src/main/java/com/example/services/PlaybackNotificationProvider.kt');
  assert.match(provider, /Log\.i\("PLAYER_BG",\s*"media notification posted"\)/);
});

test('PlayerController exposes 10s seeks, epoch guard, fades, and equalizer reattach', () => {
  const ctrl = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  assert.match(ctrl, /setSeekBackIncrementMs\(10_000L\)/);
  assert.match(ctrl, /setSeekForwardIncrementMs\(10_000L\)/);
  assert.match(ctrl, /playbackSessionEpoch/);
  assert.match(ctrl, /VolumeFadePolicy/);
  assert.match(ctrl, /fun reattachEqualizerToAudioPlayer\(\)/);
});

test('EditorialMusicPlayerScreen animates track switches with AnimatedContent', () => {
  const playerUi = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');
  assert.match(playerUi, /AnimatedContent\s*\(\s*targetState\s*=\s*state\.currentTrack\?\.id/);
});

test('Navigation wires editorial_video_player route and VideoPlayerViewModel', () => {
  const mainAct = read('app/src/main/java/com/example/MainActivity.kt');
  const mainVm = read('app/src/main/java/com/example/viewmodel/MainViewModel.kt');
  assert.match(mainAct, /composable\("editorial_video_player"\)/);
  assert.match(mainAct, /videoPlayerViewModel:\s*VideoPlayerViewModel/);
  assert.match(mainAct, /playerViewModel\.reattachEqualizerToAudioPlayer\(\)/);
  assert.match(mainVm, /NavigateToVideoPlayer/);
  assert.match(mainVm, /fun openVideoFile\(/);
});

test('VideoPlaybackController owns its own ExoPlayer separate from audio PlayerController', () => {
  const videoCtrl = read('app/src/main/java/com/example/core/video/VideoPlaybackController.kt');
  assert.match(videoCtrl, /ExoPlayer\.Builder\(context\)/);
  assert.match(videoCtrl, /EqualizerEngine\.attach\(/);
  assert.equal(videoCtrl.includes('FileClawApp'), false, 'Video controller must not depend on audio singleton');
});

test('ui/video and core/video contain zero orange or terracotta hex literals', () => {
  const files = [
    ...walkFiles('app/src/main/java/com/example/ui/video'),
    ...walkFiles('app/src/main/java/com/example/core/video')
  ].filter((f) => f.endsWith('.kt'));
  assert.ok(files.length >= 10);
  const bannedHex = /0xFF(D97757|CC785C|C66444|F97316|FB923C|EA580C|FF6B00|FF7A00)/i;
  for (const rel of files) {
    const src = read(rel);
    assert.equal(bannedHex.test(src), false, `Found banned orange/terracotta hex in ${rel}`);
    assert.equal(/terracotta/i.test(src), false, `Found banned terracotta reference in ${rel}`);
  }
});

test('EditorialVideoPlayerScreen stays within 650 lines', () => {
  const src = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  const lines = src.split('\n').length;
  assert.ok(lines <= 650, `EditorialVideoPlayerScreen.kt has ${lines} lines (max 650)`);
});

test('all 20 required video testTags are defined under ui/video', () => {
  const combined = walkFiles('app/src/main/java/com/example/ui/video')
    .filter((f) => f.endsWith('.kt'))
    .map((f) => read(f))
    .join('\n');
  const tags = [
    'video_player_screen',
    'video_surface',
    'video_seek_slider',
    'video_time_current',
    'video_time_total',
    'video_subtitle_pick',
    'video_audio_pick',
    'video_prev',
    'video_play_pause',
    'video_orientation_toggle',
    'video_menu_open',
    'video_playlist_open',
    'video_pop_player',
    'video_menu_equalizer',
    'video_speed_entry',
    'video_brightness_pill',
    'video_volume_pill',
    'video_seek_ripple',
    'video_speed_pill',
    'video_resume_toast'
  ];
  for (const tag of tags) {
    assert.ok(combined.includes(`"${tag}"`), `Missing required testTag: ${tag}`);
  }
});

test('no Visualizer, RECORD_AUDIO, or Focus Mode introduced', () => {
  const files = [
    ...walkFiles('app/src/main/java/com/example/ui/video'),
    ...walkFiles('app/src/main/java/com/example/core/video')
  ].filter((f) => f.endsWith('.kt'));
  for (const rel of files) {
    const src = read(rel);
    assert.equal(src.includes('RECORD_AUDIO'), false, `Found RECORD_AUDIO in ${rel}`);
    assert.equal(src.includes('android.media.audiofx.Visualizer'), false, `Found Visualizer in ${rel}`);
    assert.equal(/focusMode/i.test(src), false, `Found focusMode in ${rel}`);
  }
});

test('EditorialVideoPlayerScreen uses PlayerView with useController = false and PiP clamping', () => {
  const screen = read('app/src/main/java/com/example/ui/video/EditorialVideoPlayerScreen.kt');
  assert.match(screen, /useController\s*=\s*false/);
  assert.match(screen, /0\.418f/);
  assert.match(screen, /2\.39f/);
  assert.match(screen, /Pop-up player unavailable on this device/);
  assert.match(screen, /addOnPictureInPictureModeChangedListener/);
});
