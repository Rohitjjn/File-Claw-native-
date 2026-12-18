const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');
const host = read('app/src/main/java/com/example/ui/preview/docx/DocxWebViewHost.kt');
const screen = read('app/src/main/java/com/example/ui/preview/docx/DocxPreviewScreen.kt');
const viewer = read('app/src/main/assets/docx_viewer/viewer.js');
const html = read('app/src/main/assets/docx_viewer/index.html');
const instrumentation = read('app/src/androidTest/java/com/example/ui/preview/docx/DocxPreviewInstrumentationTest.kt');

test('DOCX uses one WebView and Chromium overview/native zoom cannot compete with #zoom-layer fit layout', () => {
  assert.equal((screen.match(/DocxWebViewHost\(/g) || []).length, 1);
  assert.equal((host.match(/AndroidView\(/g) || []).length, 1);
  assert.match(host, /useWideViewPort\s*=\s*true/);
  assert.match(host, /loadWithOverviewMode\s*=\s*false/);
  assert.match(host, /setSupportZoom\(false\)/);
  assert.match(html, /name="viewport" content="width=device-width, initial-scale=1\.0, minimum-scale=1\.0, maximum-scale=1\.0, user-scalable=no"/);
  assert.match(html, /#scaled-document \.docx-wrapper \{[^}]*box-sizing: border-box; width: 100%; max-width: 100%/);
  assert.match(viewer, /new ResizeObserver\(/);
  assert.match(viewer, /function recalculateFitToWidth\(/);
  assert.match(viewer, /fitReflowTimer = window\.setTimeout/);
  assert.doesNotMatch(viewer, /els\.viewport\.content\s*=/);
  assert.match(viewer, /function fitViewportWidth\(\)[\s\S]*?els\.scroller\.clientWidth/);
  assert.match(viewer, /pageNaturalWidth = Math\.max\(\.\.\.pages\.map\(page => page\.offsetWidth\)\)/);
  assert.match(viewer, /els\.document\.style\.transformOrigin = 'top left'/);
  assert.match(viewer, /els\.document\.style\.transform = `translateX\(\$\{translateX\}px\) scale\(\$\{fit\.fitScale\}\)`/);
  assert.match(viewer, /els\.document\.style\.marginBottom = `\$\{contentHeight \* \(fit\.fitScale - 1\)\}px`/);
  assert.match(viewer, /let lastKnownScrollRatio = 0/);
  assert.match(viewer, /function rememberFitScrollProgress\(\)/);
  assert.match(viewer, /Math\.abs\(fitViewportWidth\(\) - lastFitViewportWidth\) >= 1/);
  assert.match(viewer, /function alignFittedPageToGutter\(\)/);
  assert.match(viewer, /alignFittedPageToGutter\(\)/);
  assert.match(viewer, /els\.document\.style\.transform = 'none'/);
  assert.doesNotMatch(viewer, /setInterval|syncNativeScaleBounds/);
});

test('DOCX render is once per generation and leaves exactly one visible wrapper', () => {
  assert.match(viewer, /if\s*\(generation\s*===\s*lastLoadGeneration\)\s*return\s*loadPromise/);
  assert.match(viewer, /els\.document\.replaceChildren\(\)[\s\S]{0,300}renderAsync/);
  assert.match(viewer, /querySelectorAll\(['"]\.docx-wrapper['"]\)\.length/);
  assert.match(viewer, /wrappers !== 1/);
  assert.match(instrumentation, /document\.querySelectorAll\(['"]\.docx-wrapper['"]\)\.length/);
});
