const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');
const exists = (rel) => fs.existsSync(path.join(ROOT, rel));

test('Round 26 Package A: PlaybackNotificationProvider uses Media3 ActionFactory with zero getBroadcast', () => {
  const src = read('app/src/main/java/com/example/services/PlaybackNotificationProvider.kt');
  assert.equal(src.includes('PendingIntent.getBroadcast'), false);
  assert.equal(src.includes('buildMediaButtonPendingIntent'), false);
  assert.match(src, /actionFactory\?\.createMediaActionPendingIntent\(/);
  assert.match(src, /COMMAND_SEEK_TO_PREVIOUS/);
  assert.match(src, /COMMAND_PLAY_PAUSE/);
  assert.match(src, /COMMAND_SEEK_TO_NEXT/);
  assert.match(src, /createCustomAction\(/);
  assert.match(src, /NotificationArtworkPolicy\.getOrCreateFallbackBitmap\(/);
  assert.match(src, /setColorized\(true\)/);
  assert.match(src, /VISIBILITY_PUBLIC/);
  assert.match(src, /IMPORTANCE_LOW/);
});

test('Round 26 Package A: PlayerPlaybackService uses rich-first foreground guard without duplicate listener loop', () => {
  const src = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.match(src, /ensureForegroundWithCurrentCard\(\)/);
  assert.equal(src.includes('ensureMinimalForeground'), false);
  assert.equal(src.includes('sessionPlayerListener'), false);
  assert.equal(src.includes('postMediaNotificationIfActive'), false);
  assert.match(src, /onTaskRemoved[\s\S]{0,260}pauseFromTaskRemoved\(\)/);
});

test('Round 26 Package A: AndroidManifest registers MEDIA_BUTTON on PlayerPlaybackService and keeps MediaButtonReceiver', () => {
  const manifest = read('app/src/main/AndroidManifest.xml');
  const serviceBlock = manifest.match(/<service[\s\S]*?PlayerPlaybackService[\s\S]*?<\/service>/);
  assert.ok(serviceBlock, 'PlayerPlaybackService block must exist');
  assert.match(serviceBlock[0], /android\.intent\.action\.MEDIA_BUTTON/);
  assert.match(manifest, /android:name="androidx\.media3\.session\.MediaButtonReceiver"/);
});

test('Round 26 Package A: EditorialMusicPlayerScreen removes first-play notification pre-permission prompt', () => {
  const src = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');
  assert.equal(src.includes('playbackNotifPromptEvaluatedThisProcess'), false);
  assert.equal(src.includes('NotificationPromptSource'), false);
  assert.equal(src.includes('PLAYBACK_START'), false);
  assert.equal(src.includes('BackgroundNotificationPermissionDialog('), false);
  assert.match(src, /NotificationPermissionPolicy\.needsRuntimeRequest/);
});

test('Round 26 Package A: NotificationArtworkPolicy exists with 512px LruCache(6) and pure helpers', () => {
  assert.ok(exists('app/src/main/java/com/example/core/audio/NotificationArtworkPolicy.kt'));
  const src = read('app/src/main/java/com/example/core/audio/NotificationArtworkPolicy.kt');
  assert.match(src, /ARTWORK_SIZE_PX = 512/);
  assert.match(src, /CACHE_MAX_ENTRIES = 6/);
  assert.match(src, /LruCache<String, Bitmap>/);
  assert.match(src, /fun selectGradientColors\(/);
  assert.match(src, /fun extractMonogram\(/);
});

test('Round 26 Package B: SystemBarsAppearanceEffect wired in Equalizer and Music Player; equalizer?src=video route', () => {
  assert.ok(exists('app/src/main/java/com/example/ui/player/SystemBarsAppearanceEffect.kt'));
  const effect = read('app/src/main/java/com/example/ui/player/SystemBarsAppearanceEffect.kt');
  assert.match(effect, /isAppearanceLightStatusBars = !isDarkCanvas/);
  assert.match(effect, /isAppearanceLightNavigationBars = !isDarkCanvas/);

  const eq = read('app/src/main/java/com/example/ui/player/EditorialEqualizerScreen.kt');
  assert.match(eq, /SystemBarsAppearanceEffect\(isDarkCanvas = isDarkTheme\)/);

  const player = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');
  assert.match(player, /SystemBarsAppearanceEffect\(isDarkCanvas = isDarkTheme\)/);

  const main = read('app/src/main/java/com/example/MainActivity.kt');
  assert.match(main, /navigate\("equalizer\?src=video"\)/);
  assert.match(main, /route = "equalizer\?src=\{src\}"/);
  assert.match(main, /src == "video"/);
});

test('Round 26 Package C: VideoSheetsAndMenus redesign preserves tags, adds 3 sections, drag handle, badges, and empty states', () => {
  const src = read('app/src/main/java/com/example/ui/video/VideoSheetsAndMenus.kt');
  const lines = src.split(/\r?\n/).length;
  assert.ok(lines <= 650, `VideoSheetsAndMenus.kt must be <= 650 lines (got ${lines})`);

  for (const label of ['"PLAYBACK"', '"ACTIONS"']) {
    assert.ok(src.includes(label), `Missing menu section ${label}`);
  }
  assert.match(src, /Icons\.Default\.PictureInPicture\b/);
  assert.match(src, /Icons\.Default\.PictureInPictureAlt\b/);
  assert.match(src, /Icons\.Default\.MusicOff\b/);
  assert.match(src, /Icons\.Default\.SubtitlesOff\b/);
  assert.match(src, /"AUDIO TRACKS · \$\{/);
  assert.match(src, /"SUBTITLES · \$subtitleTrackCount"/);
  assert.match(src, /width\(32\.dp\)/);
  assert.match(src, /heightIn\(min = 56\.dp\)/);
  assert.match(src, /RoundedCornerShape\(0\.dp\)/);
  assert.match(src, /video_speed_entry/);
  assert.match(src, /video_speed_sheet/);
  assert.match(src, /Icons\.Default\.Check\b/);

  for (const tag of [
    'video_menu_popup',
    'video_pop_player',
    'video_pip_auto_toggle',
    'video_menu_equalizer',
    'video_speed_entry',
    'video_speed_sheet',
    'video_audio_pick',
    'video_subtitle_pick',
  ]) {
    assert.ok(src.includes(`"${tag}"`), `Missing testTag "${tag}"`);
  }
});

test('Round 26: new JVM unit tests exist', () => {
  assert.ok(exists('app/src/test/java/com/example/core/audio/NotificationArtworkPolicyTest.kt'));
});
