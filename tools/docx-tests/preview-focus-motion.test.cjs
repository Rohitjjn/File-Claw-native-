const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');
const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
const header = read('app/src/main/java/com/example/ui/preview/chrome/PreviewTopBar.kt');
const tray = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFloatingTray.kt');
const focusPill = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFocusPill.kt');

test('focus chrome overlays a stable reader viewport with synchronized easing', () => {
  assert.match(surface, /topBar = \{\}/);
  assert.match(surface, /PreviewContent\([\s\S]*?PreviewFloatingTray\([\s\S]*?PreviewHeader\([\s\S]*?modifier = Modifier\.align\(Alignment\.TopCenter\)/);
  assert.match(surface, /modifier = Modifier\.align\(Alignment\.TopStart\)/);
  for (const chrome of [header, tray, focusPill]) {
    assert.match(chrome, /tween\(280, easing = FastOutSlowInEasing\)/);
  }
});
