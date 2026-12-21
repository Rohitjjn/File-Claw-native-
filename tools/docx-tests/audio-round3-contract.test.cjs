const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = rel => fs.readFileSync(path.join(root, rel), 'utf8');
const exists = rel => fs.existsSync(path.join(root, rel));

function walkFiles(dirRel) {
  const full = path.join(root, dirRel);
  const out = [];
  if (!fs.existsSync(full)) return out;
  for (const entry of fs.readdirSync(full, { withFileTypes: true })) {
    const rel = path.join(dirRel, entry.name);
    if (entry.isDirectory()) {
      out.push(...walkFiles(rel));
    } else {
      out.push(rel.replace(/\\/g, '/'));
    }
  }
  return out;
}

test('Playback continuity policy exists and consumes entry requests', () => {
  assert.ok(exists('app/src/main/java/com/example/core/audio/PlayerEntryPolicy.kt'));
  const screen = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');
  assert.match(screen, /consumeEntryRequest/);

  const main = read('app/src/main/java/com/example/MainActivity.kt');
  assert.match(main, /activePlayerTrackPath\.value = null/);
  assert.match(main, /playerViewModel\.onPlayerScreenExit\(\)/);
});

test('Media notification provider is registered and service starts via startForegroundService', () => {
  assert.ok(exists('app/src/main/java/com/example/services/PlaybackNotificationProvider.kt'));
  const service = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.match(service, /setMediaNotificationProvider/);
  assert.doesNotMatch(service, /exoPlayer\?\.release\(/);

  const controller = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  assert.match(controller, /startForegroundService/);
  assert.doesNotMatch(controller, /context\.startService\(/);
});

test('AudioQueueRepository loads device-wide library queue without strict parent filter', () => {
  const repo = read('app/src/main/java/com/example/core/audio/AudioQueueRepository.kt');
  assert.match(repo, /fun loadDeviceLibraryQueue\(/);
  assert.doesNotMatch(repo, /fileParent != parentPath/);
});

test('Session preferences persist shuffle and repeat and BackgroundPlaybackPolicy has exit pause', () => {
  const controller = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  const models = read('app/src/main/java/com/example/core/audio/EqualizerModels.kt');
  assert.match(models, /player_session_prefs/);
  assert.match(models, /shuffle_enabled/);
  assert.match(models, /repeat_mode/);
  assert.match(models, /fun shouldPauseOnPlayerExit\(/);
  assert.match(controller, /PlayerSessionPrefsPolicy\.PREFS_NAME/);
  assert.match(controller, /KEY_SHUFFLE_ENABLED/);
  assert.match(controller, /KEY_REPEAT_MODE/);
});

test('Dynamic theme exists and repo has zero Visualizer, RECORD_AUDIO, focusMode, or new orange leaks', () => {
  assert.ok(exists('app/src/main/java/com/example/ui/player/PlayerDynamicTheme.kt'));

  const ktFiles = walkFiles('app/src/main/java').filter(f => f.endsWith('.kt'));
  const visualizerOrMic = [];
  const focusMatches = [];
  const unauthorizedOrange = [];

  const orangeRegex = /0xFF(?:D97757|C66444|C2412D|CC785C|C56546|B87A56|FF6B35|EA580C|F97316|FB923C)|#(?:d97757|c66444|c2412d|cc785c|c56546|b87a56|ff6b35|ea580c|f97316|fb923c)/i;
  const allowedOrangePrefixes = [
    'app/src/main/java/com/example/ui/player/',
    'app/src/main/java/com/example/core/audio/',
    'app/src/main/java/com/example/services/',
    'app/src/main/java/com/example/ui/component/AppearanceBottomSheet.kt',
    'app/src/main/java/com/example/ui/theme/Color.kt',
    'app/src/main/java/com/example/ui/filemanager/FileManagerDashboard.kt',
    'app/src/main/java/com/example/ui/filemanager/FileManagerModels.kt',
    'app/src/main/java/com/example/core/filemanager/FileManagerRepository.kt',
  ];

  for (const file of ktFiles) {
    const text = read(file);
    if (/\bVisualizer\b|RECORD_AUDIO/.test(text)) visualizerOrMic.push(file);
    if (/focusMode|FocusMode/.test(text)) focusMatches.push(file);
    const isAllowed = allowedOrangePrefixes.some(p => file.startsWith(p) || file === p);
    if (!isAllowed && orangeRegex.test(text)) unauthorizedOrange.push(file);
  }

  assert.deepEqual(visualizerOrMic, []);
  assert.deepEqual(focusMatches, []);
  assert.deepEqual(unauthorizedOrange, []);
});

test('Round 21 UI testTags are present across player files', () => {
  const visuals = read('app/src/main/java/com/example/ui/player/PlayerDynamicVisuals.kt');
  const sheets = read('app/src/main/java/com/example/ui/player/PlayerSheetsAndModals.kt');
  assert.match(visuals, /player_dynamic_backdrop/);
  assert.match(visuals, /player_now_playing_bars/);
  assert.match(sheets, /playlist_search_field/);
  assert.match(sheets, /playlist_source_chip/);
  assert.match(sheets, /playlist_count_label/);
});

test('PlayerController embeds artwork bytes via setArtworkData', () => {
  const controller = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  assert.match(controller, /setArtworkData/);
});

test('Round 21 JVM test suites and artwork policy exist', () => {
  assert.ok(exists('app/src/test/java/com/example/core/audio/DeviceQueueOrderPolicyTest.kt'));
  assert.ok(exists('app/src/test/java/com/example/core/audio/PlayerEntryPolicyTest.kt'));
  assert.ok(exists('app/src/test/java/com/example/core/audio/PlaybackNotificationMetadataTest.kt'));
  assert.ok(exists('app/src/test/java/com/example/core/audio/BackgroundPauseAndSessionPrefsTest.kt'));
  const controller = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  assert.match(controller, /PlaybackNotificationArtworkPolicy/);
});

test('Round 22: PlayerController uses ACTION_STOP_SERVICE and bans external stopService and replaceMediaItem', () => {
  const controller = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  assert.match(controller, /ACTION_STOP_SERVICE/);
  assert.doesNotMatch(controller, /context\.stopService/);
  assert.doesNotMatch(controller, /replaceMediaItem/);
});

test('Round 22: PlayerPlaybackService removes foreground notification gracefully without early stopSelf(startId)', () => {
  const service = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.match(service, /ACTION_STOP_SERVICE/);
  assert.match(service, /STOP_FOREGROUND_REMOVE|stopForeground\(true\)/);
  assert.doesNotMatch(service, /stopSelf\(startId\)/);
  assert.doesNotMatch(service, /empty queue with background play OFF -> stopSelf\(\)/);
});

test('Round 22: EditorialMusicPlayerScreen wires NotificationPermissionPolicy and unconditional exit BackHandler', () => {
  const screen = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');
  assert.match(screen, /NotificationPermissionPolicy/);
  assert.match(screen, /BackHandler\(enabled = true\)/);
  assert.match(screen, /playerViewModel\.onPlayerScreenExit\(\)/);
});

test('Round 22: Pre-prepare artwork attach uses loadArtworkBlocking and withTimeoutOrNull', () => {
  const loader = read('app/src/main/java/com/example/core/audio/AudioArtworkLoader.kt');
  const controller = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  assert.match(loader, /fun loadArtworkBlocking\(/);
  assert.match(controller, /withTimeoutOrNull/);
  assert.match(controller, /loadArtworkBlocking/);
});

test('Round 22: NotificationPermissionPolicyTest and PlaybackForegroundPolicyTest exist', () => {
  assert.ok(exists('app/src/test/java/com/example/core/audio/NotificationPermissionPolicyTest.kt'));
  assert.ok(exists('app/src/test/java/com/example/core/audio/PlaybackForegroundPolicyTest.kt'));
});

test('Round 22: Repo hygiene — no tmp/noop_skip.txt and no fully-qualified Composable outside ui/player/', () => {
  assert.equal(exists('tmp/noop_skip.txt'), false);

  const skipDirs = new Set(['.gradle', 'build', '.git', 'node_modules', '.agents']);
  function walkAll(dirRel) {
    const full = path.join(root, dirRel);
    const out = [];
    if (!fs.existsSync(full)) return out;
    for (const entry of fs.readdirSync(full, { withFileTypes: true })) {
      if (skipDirs.has(entry.name)) continue;
      const rel = dirRel === '.' ? entry.name : path.join(dirRel, entry.name);
      if (entry.isDirectory()) {
        out.push(...walkAll(rel));
      } else {
        out.push(rel.replace(/\\/g, '/'));
      }
    }
    return out;
  }

  const hits = [];
  for (const rel of walkAll('.')) {
    if (rel.startsWith('app/src/main/java/com/example/ui/player/')) continue;
    if (rel === 'tools/docx-tests/audio-round3-contract.test.cjs') continue;
    if (rel.endsWith('.md')) continue;
    if (!/\.(kt|txt|md|java|cjs|js)$/.test(rel)) continue;
    const text = read(rel);
    if (text.includes('@androidx.compose.runtime.Composable')) {
      hits.push(rel);
    }
  }
  assert.deepEqual(hits, []);
});

