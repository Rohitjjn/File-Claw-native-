const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');
const viewer = read('app/src/main/assets/docx_viewer/viewer.js');
const tray = read('app/src/main/java/com/example/ui/preview/docx/DocxTrayAction.kt');
const nativeZoom = read('tools/docx-tests/docx-native-zoom.test.cjs');

test('DOCX pinch/zoom uses unified #zoom-layer transforms with zero legacy double-tap click bridges', () => {
  assert.match(nativeZoom, /#zoom-layer/);
  assert.match(viewer, /function applyFitToWidth\(viewportWidth\)[\s\S]*?els\.document\.style\.transform = `translateX\(\$\{translateX\}px\) scale\(\$\{fit\.fitScale\}\)`/);
  assert.match(viewer, /function installZoomTouchHandlers\(\)/);
  assert.match(viewer, /function doubleTapAt\(/);
  assert.doesNotMatch(viewer, /onDocumentDoubleTap|zoom-anchor-space/);
});

test('DOCX tray action model exposes exactly the requested stable sequence', () => {
  const labels = [...tray.matchAll(/^\s+[A-Z]+\("([^"]+)"\),?$/gm)].map(match => match[1]);
  assert.deepEqual(labels, ['Page', 'Rotate', 'Search', 'Print', 'Edit']);
});
