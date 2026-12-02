const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');
const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
const header = read('app/src/main/java/com/example/ui/preview/chrome/PreviewTopBar.kt');
const findBar = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFindBar.kt');
const tray = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFloatingTray.kt');

test('focus chrome is icon-free, prevents header overlap, and animates with synchronized easing', () => {
  assert.match(surface, /topBar = \{\}/);
  assert.match(surface, /PreviewContent\([\s\S]*?PreviewFloatingTray\([\s\S]*?PreviewHeader\([\s\S]*?modifier = Modifier\.align\(Alignment\.TopCenter\)/);
  assert.doesNotMatch(surface, /PreviewFocusPill\(/);
  assert.match(surface, /detectTapGestures\(onTap\s*=/);
  assert.match(surface, /padding\(top = contentTopPaddingDp\)/);
  assert.match(surface, /docxTopOffsetPx = animatedHeaderOffsetPx/);
  assert.match(header, /onExpandedHeightPx/);
  assert.match(header, /MaterialTheme\.colorScheme\.surface/);
  assert.match(findBar, /MaterialTheme\.colorScheme\.surface/);
  for (const chrome of [surface, header, tray]) {
    assert.match(chrome, /tween\(280, easing = FastOutSlowInEasing\)/);
  }
});
