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

test('Round 20 equalizer and background service files exist', () => {
  assert.ok(exists('app/src/main/java/com/example/core/audio/EqualizerModels.kt'));
  assert.ok(exists('app/src/main/java/com/example/core/audio/EqualizerEngine.kt'));
  assert.ok(exists('app/src/main/java/com/example/ui/player/EditorialEqualizerScreen.kt'));
  assert.ok(exists('app/src/main/java/com/example/services/PlayerPlaybackService.kt'));
});

test('AndroidManifest declares FOREGROUND_SERVICE_MEDIA_PLAYBACK and PlayerPlaybackService exactly once', () => {
  const manifest = read('app/src/main/AndroidManifest.xml');
  const fgsMatches = manifest.match(/android\.permission\.FOREGROUND_SERVICE_MEDIA_PLAYBACK/g) || [];
  assert.equal(fgsMatches.length, 1);

  const serviceActionMatches = manifest.match(/androidx\.media3\.session\.MediaSessionService/g) || [];
  assert.equal(serviceActionMatches.length, 1);

  assert.match(manifest, /android:name="\.services\.PlayerPlaybackService"/);
  assert.match(manifest, /android:exported="false"/);
  assert.match(manifest, /android:foregroundServiceType="mediaPlayback"/);
});

test('PlayerPlaybackService wraps shared ExoPlayer and never releases it in onDestroy', () => {
  const service = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.match(service, /class PlayerPlaybackService\s*:\s*MediaSessionService\(\)/);
  assert.match(service, /playerController\.getOrCreatePlayerForSession\(\)/);
  assert.match(service, /override fun onDestroy\(\)/);
  assert.match(service, /mediaSession\?\.run/);
  assert.doesNotMatch(service, /sharedPlayer\.release\(/);
  assert.doesNotMatch(service, /exoPlayer\?\.release\(/);
  assert.doesNotMatch(service, /NotificationChannel/);
});

test('PlayerSheetsAndModals exposes Equalizer and Background play menu rows with required testTags', () => {
  const sheets = read('app/src/main/java/com/example/ui/player/PlayerSheetsAndModals.kt');
  assert.match(sheets, /label = "Equalizer"/);
  assert.match(sheets, /testTag = "player_menu_equalizer"/);
  assert.match(sheets, /label = "Background play"/);
  assert.match(sheets, /testTag = "player_menu_background_toggle"/);
  assert.match(sheets, /fun BackgroundNotificationPermissionDialog\(/);
});

test('EditorialEqualizerScreen includes required testTags and uses exact preset names', () => {
  const screen = read('app/src/main/java/com/example/ui/player/EditorialEqualizerScreen.kt');
  assert.match(screen, /testTag\("equalizer_screen"\)/);
  assert.match(screen, /testTag\("equalizer_toggle"\)/);
  assert.match(screen, /testTag\("equalizer_reset"\)/);
  assert.match(screen, /testTag\("equalizer_band_\$\{band\.index\}"\)/);
  assert.match(screen, /EqualizerStatePolicy\.PRESET_NAMES/);
  assert.match(screen, /EqualizerStatePolicy\.PRESET_CUSTOM/);
  assert.match(screen, /EqualizerStatePolicy\.presetTestTag\(presetName\)/);
});

test('EqualizerModels defines all 6 presets in exact order and values', () => {
  const models = read('app/src/main/java/com/example/core/audio/EqualizerModels.kt');
  const expected = [
    ['PRESET_FLAT', 'listOf(0, 0, 0, 0, 0)'],
    ['PRESET_BASS_BOOST', 'listOf(90, 60, 20, 0, 0)'],
    ['PRESET_VOCAL', 'listOf(-20, 25, 70, 35, 0)'],
    ['PRESET_TREBLE_BOOST', 'listOf(0, 0, 10, 55, 90)'],
    ['PRESET_ROCK', 'listOf(65, 35, -15, 45, 60)'],
    ['PRESET_ELECTRONIC', 'listOf(80, 45, -5, 20, 70)'],
  ];

  let prevIndex = -1;
  for (const [key, values] of expected) {
    const pattern = new RegExp(`${key}\\s+to\\s+${values.replace(/[()]/g, '\\$&')}`);
    const match = models.match(pattern);
    assert.ok(match, `Missing preset mapping for ${key} -> ${values}`);
    assert.ok(match.index > prevIndex, `Preset ${key} is out of order`);
    prevIndex = match.index;
  }

  assert.match(models, /Background play on — notification and lock-screen controls added/);
  assert.match(models, /Background play off — music pauses when you leave the app/);
  assert.match(models, /Notification blocked — playback continues but without controls/);
});

test('No Focus Mode symbols, no legacy AudioPlayer calls, and palette remains scoped', () => {
  const ktFiles = walkFiles('app/src/main/java/com/example').filter(f => f.endsWith('.kt'));
  const focusMatches = [];
  const legacyAudioPlayer = [];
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
    if (/focusMode|FocusMode/.test(text)) {
      focusMatches.push(file);
    }
    if (/\bAudioPlayer\(/.test(text)) {
      legacyAudioPlayer.push(file);
    }
    const isAllowed = allowedOrangePrefixes.some(prefix => file.startsWith(prefix) || file === prefix);
    if (!isAllowed && orangeRegex.test(text)) {
      unauthorizedOrange.push(file);
    }
  }

  assert.deepEqual(focusMatches, [], `Unexpected focusMode references: ${focusMatches.join(', ')}`);
  assert.deepEqual(legacyAudioPlayer, [], `Unexpected legacy AudioPlayer( calls: ${legacyAudioPlayer.join(', ')}`);
  assert.deepEqual(unauthorizedOrange, [], `Unauthorized orange hexes found in: ${unauthorizedOrange.join(', ')}`);
});
