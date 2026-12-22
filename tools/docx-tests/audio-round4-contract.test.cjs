const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const ROOT = path.resolve(__dirname, '../..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');
const exists = (rel) => fs.existsSync(path.join(ROOT, rel));

test('PlaybackNotificationPostPolicy exists with decidePostMediaCard and decideTransportAction', () => {
  assert.ok(exists('app/src/main/java/com/example/core/audio/PlaybackNotificationPostPolicy.kt'));
  const src = read('app/src/main/java/com/example/core/audio/PlaybackNotificationPostPolicy.kt');
  assert.match(src, /fun decidePostMediaCard\(/);
  assert.match(src, /fun decideTransportAction\(/);
  assert.match(src, /fun shouldPauseOnTaskRemoved\(/);
});

test('PlaybackNotificationProvider exposes buildMediaStyleNotification with MediaButtonReceiver intents', () => {
  const src = read('app/src/main/java/com/example/services/PlaybackNotificationProvider.kt');
  assert.match(src, /fun buildMediaStyleNotification\(/);
  assert.match(src, /ACTION_NOTIFICATION_CLOSE/);
  assert.match(src, /MediaButtonReceiver::class\.java/);
  assert.match(src, /KEYCODE_MEDIA_PREVIOUS/);
  assert.match(src, /KEYCODE_MEDIA_PLAY_PAUSE/);
  assert.match(src, /KEYCODE_MEDIA_NEXT/);
});

test('PlaybackNotificationProvider keeps setMediaNotificationProvider compatibility and createMinimalPausedNotification', () => {
  const provider = read('app/src/main/java/com/example/services/PlaybackNotificationProvider.kt');
  const service = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.match(provider, /fun createMinimalPausedNotification\(/);
  assert.match(service, /setMediaNotificationProvider\(notificationProvider\)/);
});

test('PlayerPlaybackService attaches Player.Listener and directly calls startForeground with buildMediaStyleNotification', () => {
  const src = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.match(src, /private val sessionPlayerListener = object : Player\.Listener/);
  assert.match(src, /queueAwarePlayer\.addListener\(sessionPlayerListener\)/);
  assert.match(src, /notificationProvider\.buildMediaStyleNotification\(session\)/);
  assert.match(src, /FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK/);
});

test('PlayerPlaybackService handles ACTION_NOTIFICATION_CLOSE in onStartCommand', () => {
  const src = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.match(src, /ACTION_NOTIFICATION_CLOSE[\s\S]{0,120}handleCloseCommand\(\)/);
});

test('PlayerPlaybackService onTaskRemoved removes keepAlive and always pauses without clearing queue', () => {
  const src = read('app/src/main/java/com/example/services/PlayerPlaybackService.kt');
  assert.equal(src.includes('keepAlive'), false, 'keepAlive branch must be deleted from onTaskRemoved');
  assert.match(src, /override fun onTaskRemoved[\s\S]{0,260}pauseFromTaskRemoved\(\)/);
  assert.match(src, /override fun onTaskRemoved[\s\S]{0,260}stopServiceGracefully\(\)/);
});

test('PlayerController implements pauseFromTaskRemoved without clearing media items', () => {
  const src = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  const idx = src.indexOf('fun pauseFromTaskRemoved()');
  assert.ok(idx !== -1, 'pauseFromTaskRemoved must exist');
  const body = src.slice(idx, idx + 500);
  assert.match(body, /player\.pause\(\)/);
  assert.equal(body.includes('clearMediaItems'), false, 'pauseFromTaskRemoved must not clear queue');
});

test('AndroidManifest registers exported Media3 MediaButtonReceiver', () => {
  const manifest = read('app/src/main/AndroidManifest.xml');
  assert.match(manifest, /android:name="androidx\.media3\.session\.MediaButtonReceiver"/);
  assert.match(manifest, /android:exported="true"/);
  assert.match(manifest, /android\.intent\.action\.MEDIA_BUTTON/);
});

test('DeviceQueueOrderPolicy uses stable device-wide ordering without tapped-track-first reorder', () => {
  const src = read('app/src/main/java/com/example/core/audio/DeviceQueueOrderPolicy.kt');
  assert.match(src, /lastModifiedMs\.compareTo/);
  assert.equal(src.includes('sameFolderRest'), false, 'sameFolderRest reordering must be removed');
  assert.equal(src.includes('ordered.add(targetTrack)'), false, 'tapped-track-first reordering must be removed');
});

test('AudioQueueRepository queries MediaStore in stable recency order', () => {
  const src = read('app/src/main/java/com/example/core/audio/AudioQueueRepository.kt');
  assert.match(src, /MediaStore\.Audio\.Media\.DATE_MODIFIED\} DESC/);
});

test('PlayerController openTrack reuses loaded device-wide queue without folder restriction', () => {
  const src = read('app/src/main/java/com/example/core/audio/PlayerController.kt');
  assert.match(src, /if \(existingInQueueIdx >= 0 && _uiState\.value\.libraryMode\)/);
  assert.equal(src.includes('targetParent == activeSessionFolderPath'), false);
});

test('PlaylistBottomSheet header always reads Library with device track count', () => {
  const src = read('app/src/main/java/com/example/ui/player/PlayerSheetsAndModals.kt');
  assert.match(src, /text = "Library"/);
  assert.match(src, /"track" else "tracks"\} on device/);
  assert.match(src, /"playlist_count_label"/);
});

test('EditorialMusicPlayerScreen implements landscape two-pane row preserving all control tags', () => {
  const src = read('app/src/main/java/com/example/ui/player/EditorialMusicPlayerScreen.kt');
  assert.match(src, /Configuration\.ORIENTATION_LANDSCAPE/);
  assert.match(src, /"audio_player_landscape_row"/);
  assert.match(src, /weight\(0\.42f\)/);
  assert.match(src, /weight\(0\.58f\)/);
  for (const tag of ['player_shuffle', 'player_prev', 'player_play_pause', 'player_next', 'player_repeat']) {
    const count = (src.match(new RegExp(`"${tag}"`, 'g')) || []).length;
    assert.ok(count >= 2, `Expected "${tag}" in both portrait and landscape layouts (found ${count})`);
  }
});

test('PlaybackNotificationPostPolicyTest and DeviceQueueOrderPolicyTest exist', () => {
  assert.ok(exists('app/src/test/java/com/example/core/audio/PlaybackNotificationPostPolicyTest.kt'));
  assert.ok(exists('app/src/test/java/com/example/core/audio/DeviceQueueOrderPolicyTest.kt'));
});
