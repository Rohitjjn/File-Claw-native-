const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.resolve(__dirname, '../..');
const read = relative => fs.readFileSync(path.join(root, relative), 'utf8');

const pdfFiles = [
  'PdfPreviewScreen.kt',
  'PdfWebViewHost.kt',
  'PdfWebViewClient.kt',
  'PdfWebViewGestures.kt',
  'PdfJsBridge.kt',
  'PdfPageScrubber.kt',
  'PdfTrayAction.kt'
];

test('PDF preview is modularized into ui.preview.pdf and delegated from PdfPreview', () => {
  for (const name of pdfFiles) {
    const file = path.join(root, 'app/src/main/java/com/example/ui/preview/pdf', name);
    assert.ok(fs.existsSync(file), `Missing PDF module file: ${name}`);
    assert.match(fs.readFileSync(file, 'utf8'), /package com\.example\.ui\.preview\.pdf/);
  }
  const wrapper = read('app/src/main/java/com/example/ui/preview/viewers/PdfPreview.kt');
  assert.match(wrapper, /package com\.example\.ui\.preview\.viewers/);
  assert.match(wrapper, /PdfPreviewScreen\(/);
});

test('PDF preview removes loading skeletons and uses DOCX-style white loading overlay with black spinner', () => {
  const screen = read('app/src/main/java/com/example/ui/preview/pdf/PdfPreviewScreen.kt');
  const html = read('app/src/main/assets/pdfjs/search.html');
  assert.doesNotMatch(screen, /PdfOpeningSkeleton/);
  assert.doesNotMatch(html, /\.pdf-page\.skeleton|showRecordSkeleton|clearRecordSkeleton|pdf-skeleton-pulse/);
  assert.match(screen, /PDF_LOADING_SPINNER_TEST_TAG/);
  assert.match(screen, /CircularProgressIndicator\([\s\S]*?color = Color\.Black[\s\S]*?trackColor = Color\.White/);
  assert.match(screen, /"Loading document"/);
});

test('PDF preview uses topContentOffsetPx translation for smooth focus mode and keeps all five tray actions', () => {
  const screen = read('app/src/main/java/com/example/ui/preview/pdf/PdfPreviewScreen.kt');
  const surface = read('app/src/main/java/com/example/ui/preview/viewers/PreviewScreenSurface.kt');
  const content = read('app/src/main/java/com/example/ui/preview/viewers/PreviewContent.kt');
  const tray = read('app/src/main/java/com/example/ui/preview/chrome/PreviewFloatingTray.kt');

  assert.match(screen, /topContentOffsetPx:\s*Float/);
  assert.match(screen, /graphicsLayer\s*\{\s*translationY = topContentOffsetPx\s*\}/);
  assert.match(surface, /FileContentState\.PdfSuccess/);
  assert.match(surface, /pdfTopOffsetPx = animatedHeaderOffsetPx/);
  assert.match(content, /topContentOffsetPx = state\.pdfTopOffsetPx/);
  assert.match(content, /PdfLoadingOverlay\(/);
  assert.match(tray, /PreviewTrayKind\.PDF -> \{[\s\S]*PagePill[\s\S]*ROTATE[\s\S]*FIND[\s\S]*PRINT[\s\S]*SHARE/);
});

test('PDF preview implements 60fps native double-tap zoom matching DOCX without JS click timer conflicts', () => {
  const gestures = read('app/src/main/java/com/example/ui/preview/pdf/PdfWebViewGestures.kt');
  const host = read('app/src/main/java/com/example/ui/preview/pdf/PdfWebViewHost.kt');
  const html = read('app/src/main/assets/pdfjs/search.html');

  assert.match(gestures, /fun WebView\.installPdfGestureListeners/);
  assert.match(gestures, /fun WebView\.animatePdfDoubleTapZoom/);
  assert.match(gestures, /PathInterpolator\(0\.25f, 0\.1f, 0\.25f, 1\.0f\)/);
  assert.match(gestures, /PixelCopy\.request/);
  assert.match(gestures, /postVisualStateCallback/);
  assert.match(gestures, /zoomBy\(target \/ current\)/);
  assert.match(host, /installPdfGestureListeners\(/);
  assert.match(host, /animatePdfDoubleTapZoom\(/);
  assert.doesNotMatch(host, /setPdfZoom\(1\.0\)/);
  assert.doesNotMatch(html, /bridgeCall\('onPdfDoubleTap'\)|bridgeCall\('onPdfSingleTap'\)/);
});

test('PDF multi-page loading avoids WebView 206/AbortController failure via HTTP 200 slice transport and null encoding', () => {
  const responder = read('app/src/main/java/com/example/utils/PdfRangeResponder.kt');
  const client = read('app/src/main/java/com/example/ui/preview/pdf/PdfWebViewClient.kt');
  const bridge = read('app/src/main/java/com/example/ui/preview/pdf/PdfJsBridge.kt');
  const html = read('app/src/main/assets/pdfjs/search.html');

  assert.doesNotMatch(responder, /"binary"/);
  assert.match(responder, /fun respondSlice\(/);
  assert.match(client, /parsePdfSliceQuery\(/);
  assert.match(client, /PdfRangeResponder\.respondSlice/);
  assert.match(bridge, /fun getPdfByteLength\(\): Long/);
  assert.match(html, /PDFDataRangeTransport/);
  assert.match(html, /\?rangeStart=/);
  assert.match(html, /getPdfByteLength/);
});

