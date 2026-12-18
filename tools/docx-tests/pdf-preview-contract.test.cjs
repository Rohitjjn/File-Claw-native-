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

test('PDF preview uses unified #zoom-layer transform zoom and pre-boot PdfRenderer dimension probe', () => {
  const gestures = read('app/src/main/java/com/example/ui/preview/pdf/PdfWebViewGestures.kt');
  const host = read('app/src/main/java/com/example/ui/preview/pdf/PdfWebViewHost.kt');
  const screen = read('app/src/main/java/com/example/ui/preview/pdf/PdfPreviewScreen.kt');
  const html = read('app/src/main/assets/pdfjs/search.html');

  assert.match(screen, /fun probePdfRenderRoute\(/);
  assert.match(screen, /PdfRenderer\(/);
  assert.match(screen, /if \(preflightPassed && routeResolved && pdfErrorMessage == null\)/);
  assert.match(host, /setSupportZoom\(false\)/);
  assert.match(host, /installPdfGestureListeners\(/);
  assert.match(host, /animatePdfDoubleTapZoom\(/);
  assert.match(gestures, /fun WebView\.installPdfGestureListeners/);
  assert.match(gestures, /fun WebView\.animatePdfDoubleTapZoom/);
  assert.match(gestures, /window\.pdfDoubleTapAt/);
  assert.doesNotMatch(gestures, /zoomBy\(|PixelCopy\.request|ValueAnimator\.ofFloat|postVisualStateCallback/);
  assert.doesNotMatch(html, /bridgeCall\('onPdfDoubleTap'\)|bridgeCall\('onPdfSingleTap'\)/);
  assert.doesNotMatch(html, /fastPassPixelBudget|needsUpgradePass|followupDone|classifyImageHeavyPage|onRouteSample/);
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

test('PDF zoom anchors against #zoom-layer with 300ms debounced crisp rerender and @media print reset', () => {
  const gestures = read('app/src/main/java/com/example/ui/preview/pdf/PdfWebViewGestures.kt');
  const html = read('app/src/main/assets/pdfjs/search.html');

  assert.match(html, /#zoom-layer\s*\{[^}]*transform-origin:\s*0 0/);
  assert.match(html, /function pdfDoubleTapAt\(/);
  assert.match(html, /200ms cubic-bezier\(0\.25, 0\.1, 0\.25, 1\)/);
  assert.match(html, /schedulePdfCrispRerender\(/);
  assert.match(html, /setPdfRenderScale\(pdfZoomState\.scale\)/);
  assert.match(html, /@media print[\s\S]*?#zoom-layer\s*\{[^}]*transform:\s*none\s*!important/);
  assert.doesNotMatch(html, /zoom-anchor-space/);
  assert.doesNotMatch(gestures, /zoom-anchor-space/);
});

test('PDF rotation avoids black blink via light window background, crossfade rotation, and resize width guard', () => {
  const themes = read('app/src/main/res/values/themes.xml');
  const effects = read('app/src/main/java/com/example/ui/preview/chrome/PreviewWindowEffects.kt');
  const html = read('app/src/main/assets/pdfjs/search.html');

  assert.match(themes, /android:windowBackground">@color\/claude_alabaster</);
  assert.match(effects, /ROTATION_ANIMATION_CROSSFADE/);
  assert.match(html, /Math\.abs\(nextWidth - lastLayoutWidth\) < 2/);
  assert.match(html, /setPdfZoom\(currentZoom, true\)/);
  assert.match(html, /restoreScrollAnchor\(preservedAnchor\)/);
});

test('PDF and DOCX share live Google-Drive-style continuous right-edge DocumentFastScroller', () => {
  const scroller = read('app/src/main/java/com/example/ui/preview/chrome/DocumentFastScroller.kt');
  const pdfScrubber = read('app/src/main/java/com/example/ui/preview/pdf/PdfPageScrubber.kt');
  const pdfScreen = read('app/src/main/java/com/example/ui/preview/pdf/PdfPreviewScreen.kt');
  const pdfHtml = read('app/src/main/assets/pdfjs/search.html');
  const docxScreen = read('app/src/main/java/com/example/ui/preview/docx/DocxPreviewScreen.kt');
  const docxViewer = read('app/src/main/assets/docx_viewer/viewer.js');

  assert.doesNotMatch(scroller, /MainViewModel/);
  assert.match(scroller, /detectVerticalDragGestures/);
  assert.match(scroller, /onScrubFraction\(f\)/);
  assert.match(scroller, /releasedLatchUntilMs/);
  assert.match(pdfScrubber, /DocumentFastScroller\(/);
  assert.match(pdfScreen, /scrollToPdfFraction/);
  assert.match(pdfHtml, /function scrollToPdfFraction\(fraction\)/);
  assert.match(pdfHtml, /behavior:\s*'instant'/);
  assert.match(docxScreen, /DocumentFastScroller\(/);
  assert.match(docxScreen, /DocxViewer\.scrollToFraction/);
  assert.match(docxViewer, /scrollToFraction\(fraction\)/);
});

test('PDF pre-flight validation, WebView cleanup, and cache optimization stay wired', () => {
  const validator = read('app/src/main/java/com/example/core/format/PdfDocumentValidator.kt');
  const pdfScreen = read('app/src/main/java/com/example/ui/preview/pdf/PdfPreviewScreen.kt');
  const pdfHost = read('app/src/main/java/com/example/ui/preview/pdf/PdfWebViewHost.kt');
  const docxCache = read('app/src/main/java/com/example/ui/preview/docx/DocxCacheManager.kt');
  const cacheManager = read('app/src/main/java/com/example/utils/CacheManager.kt');

  assert.match(validator, /fun validate\(file: File\)/);
  assert.match(pdfScreen, /PdfDocumentValidator\.validate/);
  assert.match(pdfHost, /disposePdfReader\(\)/);
  assert.match(docxCache, /fun prune\(\)/);
  assert.match(docxCache, /sweepStaleAndOrphanFiles/);
  assert.match(cacheManager, /docx_cache/);
  assert.match(cacheManager, /DocxCacheManager\(docxCacheDir\)\.prune\(\)/);
});


