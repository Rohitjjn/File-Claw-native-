const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');
const host = read('app/src/main/java/com/example/ui/preview/docx/DocxWebViewHost.kt');
const client = read('app/src/main/java/com/example/ui/preview/docx/DocxWebViewClient.kt');
const launcher = read('app/src/main/java/com/example/ui/preview/docx/DocxExternalLinkLauncher.kt');
const screen = read('app/src/main/java/com/example/ui/preview/docx/DocxPreviewScreen.kt');
const html = read('app/src/main/assets/docx_viewer/index.html');
const viewer = read('app/src/main/assets/docx_viewer/viewer.js');
const viewportFit = read('app/src/main/assets/docx_viewer/viewport-fit.js');
const gestures = read('app/src/main/java/com/example/ui/preview/docx/DocxWebViewGestures.kt');
const policy = read('app/src/main/java/com/example/core/format/DocxZoomPolicy.kt');
const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');

test('DOCX uses unified JS #zoom-layer transform zoom with native WebView zoom disabled', () => {
  assert.match(host, /setSupportZoom\(false\)/);
  assert.match(host, /builtInZoomControls\s*=\s*false/);
  assert.match(host, /displayZoomControls\s*=\s*false/);
  assert.match(host, /useWideViewPort\s*=\s*true/);
  assert.match(host, /loadWithOverviewMode\s*=\s*false/);
  assert.doesNotMatch(host, /\b(?:web|page)\.scale\b/);
  assert.match(host, /modifier = modifier\.fillMaxSize\(\)\.clipToBounds\(\)/);
  assert.doesNotMatch(client, /override fun onScaleChanged\(/);
  assert.match(client, /onExternalUrl\(uri\)/);
  assert.match(client, /appassets\.androidplatform\.net/);
  assert.match(launcher, /Intent\.ACTION_VIEW/);
  assert.match(launcher, /setOf\("http", "https", "mailto", "tel"\)/);
  assert.match(launcher, /ActivityNotFoundException/);
  assert.match(host, /installDocxGestureListeners\(/);
  assert.match(host, /animateDocxDoubleTapZoom\(/);
  assert.match(host, /launchDocxExternalLink\(context, uri\)/);

  // Unified JS transform zoom & gesture bridge
  assert.match(gestures, /onSingleTapConfirmed/);
  assert.match(gestures, /onDoubleTap/);
  assert.match(gestures, /DocxZoomPolicy\.doubleTapTarget/);
  assert.match(gestures, /window\.DocxViewer\.doubleTapAt/);
  assert.match(policy, /const val MAX_ZOOM = 10\.00f/);
  assert.match(policy, /fun doubleTapTarget\(zoom: Float\): Float = if \(coerce\(zoom\) < 1\.5f\) 4\.0f else DEFAULT_ZOOM/);

  // Zero Round 15 native zoomBy / ValueAnimator / PixelCopy / zoom-anchor-space hacks
  assert.doesNotMatch(gestures, /zoomBy\(/);
  assert.doesNotMatch(gestures, /ValueAnimator\.ofFloat/);
  assert.doesNotMatch(gestures, /PixelCopy\.request/);
  assert.doesNotMatch(gestures, /zoom-anchor-space/);
  assert.doesNotMatch(viewer, /zoom-anchor-space|startZoomAnchorCorrection|startZoomAnchor/);
  assert.doesNotMatch(html, /zoom-anchor-space/);

  // Viewport locks browser pinch so #zoom-layer owns pinch + 4-edge pan + double-tap
  assert.match(html, /id="docx-viewport" name="viewport" content="width=device-width, initial-scale=1\.0, minimum-scale=1\.0, maximum-scale=1\.0, user-scalable=no"/);
  assert.match(html, /#zoom-layer\s*\{[^}]*transform-origin:\s*0 0/);
  assert.match(html, /<div id="stage"><div id="zoom-layer"><div id="scaled-document"><\/div><\/div><\/div>/);
  assert.match(html, /@media print[\s\S]*?#zoom-layer\s*\{[^}]*transform:\s*none\s*!important/);
  assert.match(html, /#scaled-document a\s*\{[^}]*pointer-events:\s*auto/);
  assert.match(viewer, /function applyZoomTransform\(animate\)/);
  assert.match(viewer, /200ms cubic-bezier\(0\.25, 0\.1, 0\.25, 1\)/);
  assert.match(viewer, /translate\(\$\{zoomState\.tx\}px, \$\{zoomState\.ty\}px\) scale\(\$\{zoomState\.scale\}\)/);
  assert.match(viewer, /function installZoomTouchHandlers\(\)/);
  assert.match(viewer, /function doubleTapAt\(/);
  assert.match(viewportFit, /function calculate\(viewportWidth, pageWidth, visualMargin = 12\)/);
  assert.match(viewer, /DocxViewportFit\.calculate/);
  assert.match(viewer, /new ResizeObserver\(/);

  assert.doesNotMatch(screen, /detectTransformGestures|pointerInput/);
  assert.match(surface, /usesReaderGestures = .*docx/);
  assert.match(surface, /if \(!usesReaderGestures\)/);
});

test('DOCX loading UI is a white surface with only a black spinner and fixed label', () => {
  assert.match(screen, /internal fun DocxLoadingOverlay\(\)/);
  assert.match(screen, /color = Color\.White/);
  assert.match(screen, /CircularProgressIndicator\([\s\S]*?color = Color\.Black/);
  assert.match(screen, /Text\(\s*"Loading document"/);
  assert.doesNotMatch(screen, /MenuBook|Loading Word document|LinearProgressIndicator/);
});

test('DOCX light mode uses a light-grey canvas and white document cards', () => {
  assert.match(html, /#zoom-layer\s*\{[^}]*padding:\s*12px 12px 148px 12px/i);
  assert.match(html, /--paper:\s*#f0f0f0/i);
  assert.match(html, /--page-paper:\s*#ffffff/i);
  assert.match(screen, /lightCanvas = Color\(0xFFF0F0F0\)/);
  assert.match(screen, /lightPage = Color\.White/);
  assert.match(screen, /paper = if \(isNightMode\) ClaudeOnyx else lightCanvas/);
  assert.match(screen, /pagePaper = if \(isNightMode\) ClaudeDarkSurface else lightPage/);
});
