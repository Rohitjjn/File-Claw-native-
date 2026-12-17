(function () {
    'use strict';
    const MAX_BYTES = 25 * 1024 * 1024;
    const MAX_TEXT_CHARS = 2000000;
    const MAX_MATCHES = 500;
    const els = {};
    let renderId = 0;
    let matches = [];
    let currentSearchQuery = '';
    let totalMatches = 0;
    let matchesTruncated = false;
    let matchIndex = -1;
    let searchObserver;
    let readySent = false;
    let activePage = 0;
    let fitScale = 1;
    let lastLoadGeneration = null;
    let loadPromise = null;
    let renderQueue = Promise.resolve();
    let printMode = false;
    let pageNaturalWidth = 0;
    let lastFitViewportWidth = 0;
    let lastKnownScrollRatio = 0;
    let fitResizeObserver = null;
    let fitReflowTimer = 0;
    let zoomAnchorFrame = 0;
    let zoomAnchorInitialized = false;
    let zoomBaseScrollLeft = 0;
    let zoomPadTop = 0;
    let zoomPadBottom = 0;

    function send(method, payload) {
        try {
            const bridge = window.DocxBridge;
            if (bridge && typeof bridge[method] === 'function') {
                bridge[method](JSON.stringify(payload));
            }
        } catch (_) { /* A detached WebView cannot receive callbacks. */ }
    }

    function status(message, error) {
        els.status.hidden = !message;
        els.status.textContent = message || '';
        els.status.classList.toggle('error', !!error);
    }

    function visibleLayoutMetrics() {
        const rect = els.document.getBoundingClientRect();
        const viewport = els.scroller.getBoundingClientRect();
        const pages = Array.from(els.document.querySelectorAll('.docx, section.docx'));
        let visiblePageCount = 0;
        let top = Number.POSITIVE_INFINITY;
        let bottom = 0;
        let right = 0;
        pages.forEach(page => {
            const box = page.getBoundingClientRect();
            top = Math.min(top, box.top);
            bottom = Math.max(bottom, box.bottom);
            right = Math.max(right, box.right);
            if (box.width > 16 && box.height > 16 && box.right > viewport.left && box.left < viewport.right &&
                box.bottom > viewport.top && box.top < viewport.bottom) visiblePageCount++;
        });
        const contentHeight = Math.max(els.document.scrollHeight || 0, rect.height || 0,
            Number.isFinite(top) ? bottom - top : 0);
        const contentWidth = Math.max(els.document.scrollWidth || 0, rect.width || 0, right - rect.left);
        return { pageCount: pages.length, contentHeight, contentWidth, visiblePageCount };
    }

    function visibleContent() {
        const metrics = visibleLayoutMetrics();
        const text = (els.document.innerText || '').trim().length > 0;
        const image = Array.from(els.document.querySelectorAll('img')).some(i => i.complete && i.naturalWidth > 0);
        const table = !!els.document.querySelector('table');
        return window.DocxRenderReadiness.hasVisibleLayout(metrics) && (text || image || table);
    }

    function pageCount() {
        return els.document.querySelectorAll('.docx, section.docx').length;
    }

    function reportPage() {
        const pages = Array.from(els.document.querySelectorAll('.docx, section.docx'));
        if (!pages.length) return 1;
        const center = els.scroller.getBoundingClientRect().top + Math.min(els.scroller.clientHeight * .45, 240);
        let nearest = 0;
        let distance = Number.POSITIVE_INFINITY;
        pages.forEach((page, index) => {
            const rect = page.getBoundingClientRect();
            const candidate = Math.abs((rect.top + rect.bottom) / 2 - center);
            if (candidate < distance) { distance = candidate; nearest = index; }
        });
        if (nearest !== activePage) {
            activePage = nearest;
            send('onPageChanged', { page: nearest + 1, pages: pages.length });
        }
        return nearest + 1;
    }

    function contentScrollBounds() {
        if (!els.scroller) return { minTop: 0, maxTop: 0 };
        const minTop = zoomAnchorInitialized ? zoomPadTop : 0;
        const maxRaw = Math.max(0, els.scroller.scrollHeight - els.scroller.clientHeight);
        const maxTop = zoomAnchorInitialized ? Math.max(minTop, maxRaw - zoomPadBottom) : maxRaw;
        return { minTop, maxTop };
    }

    function clampUnzoomedScrollerBounds() {
        if (!els.scroller || !zoomAnchorInitialized || window.__docxDoubleTapZoomActive || printMode) return;
        const v = window.visualViewport;
        const baseFit = window.__docxNativeFitScale || fitScale || 1;
        const scale = v && v.scale > 0 ? v.scale : 1;
        if (scale > baseFit * 1.05) return;
        if (Math.abs(els.scroller.scrollLeft - zoomBaseScrollLeft) > 0.5) {
            els.scroller.scrollLeft = zoomBaseScrollLeft;
        }
        const bounds = contentScrollBounds();
        if (els.scroller.scrollTop < bounds.minTop) {
            els.scroller.scrollTop = bounds.minTop;
        } else if (els.scroller.scrollTop > bounds.maxTop) {
            els.scroller.scrollTop = bounds.maxTop;
        }
    }

    function refreshZoomAnchorMetrics() {
        if (!els.scroller || !els.document) return { initialized: false };
        const stageStyle = els.stage ? getComputedStyle(els.stage) : null;
        zoomPadTop = stageStyle ? (parseFloat(stageStyle.paddingTop) || 0) : 0;
        zoomPadBottom = stageStyle ? (parseFloat(stageStyle.paddingBottom) || 0) : 0;
        const docRect = els.document.getBoundingClientRect();
        const scrollerRect = els.scroller.getBoundingClientRect();
        zoomBaseScrollLeft = Math.max(0, els.scroller.scrollLeft + (docRect.left - scrollerRect.left));
        const v = window.visualViewport;
        const scale = v && v.scale > 0 ? v.scale : 1;
        window.__docxInitialZoomMetrics = {
            initialized: true,
            scale,
            baseScrollLeft: zoomBaseScrollLeft,
            padTop: zoomPadTop,
            padBottom: zoomPadBottom,
            scrollTop: els.scroller.scrollTop
        };
        return window.__docxInitialZoomMetrics;
    }

    function initZoomAnchorSpace() {
        if (printMode || !els.scroller || !els.document) return { initialized: false };
        if (!zoomAnchorInitialized || !els.scroller.classList.contains('zoom-anchor-space')) {
            const b = els.document.getBoundingClientRect();
            els.scroller.classList.add('zoom-anchor-space');
            void els.scroller.offsetWidth;
            const a = els.document.getBoundingClientRect();
            els.scroller.scrollLeft = Math.max(0, els.scroller.scrollLeft + (a.left - b.left));
            els.scroller.scrollTop = Math.max(0, els.scroller.scrollTop + (a.top - b.top));
            zoomAnchorInitialized = true;
        }
        const metrics = refreshZoomAnchorMetrics();
        clampUnzoomedScrollerBounds();
        return metrics;
    }

    function reportScrollProgress() {
        if (!els.scroller || !readySent) return;
        clampUnzoomedScrollerBounds();
        const bounds = contentScrollBounds();
        const span = Math.max(0, bounds.maxTop - bounds.minTop);
        const progress = span > 0 ? Math.min(1, Math.max(0, (els.scroller.scrollTop - bounds.minTop) / span)) : 0;
        const totalPages = pageCount();
        const page = reportPage();
        send('onScrollProgress', { progress, page, pages: totalPages });
    }

    function reportReady(id) {
        if (id !== renderId || readySent) return;
        const metrics = visibleLayoutMetrics();
        if (!window.DocxRenderReadiness.hasVisibleLayout(metrics) || !visibleContent()) return;
        if (!printMode) initZoomAnchorSpace();
        readySent = true;
        rememberFitScrollProgress();
        status('');
        send('onDocumentVisuallyRendered', {
            generation: id,
            pageCount: metrics.pageCount,
            contentHeight: Math.ceil(metrics.contentHeight),
            contentWidth: Math.ceil(metrics.contentWidth),
            visiblePageCount: metrics.visiblePageCount,
            fitScale
        });
        observeViewportWidth();
        reportPage();
        reportScrollProgress();
    }

    function clearHighlights() {
        for (const mark of els.document.querySelectorAll('mark.docx-highlight')) {
            const parent = mark.parentNode;
            if (!parent) continue;
            parent.replaceChild(document.createTextNode(mark.textContent || ''), mark);
            parent.normalize();
        }
        matches = [];
        currentSearchQuery = '';
        totalMatches = 0;
        matchesTruncated = false;
        matchIndex = -1;
    }

    function search(query) {
        clearHighlights();
        const needle = String(query || '').trim();
        if (!needle || needle.length > 256) {
            send('onSearchResults', { total: 0, current: 0, truncated: false });
            return;
        }
        currentSearchQuery = needle;
        const walker = document.createTreeWalker(els.document, NodeFilter.SHOW_TEXT, {
            acceptNode(node) {
                if (!node.nodeValue || !node.nodeValue.trim()) return NodeFilter.FILTER_REJECT;
                const parent = node.parentElement;
                if (!parent || /^(SCRIPT|STYLE|MARK)$/i.test(parent.tagName) || parent.closest('svg, math, noscript')) return NodeFilter.FILTER_REJECT;
                return NodeFilter.FILTER_ACCEPT;
            }
        });
        const nodes = [];
        let totalChars = 0;
        while (walker.nextNode() && nodes.length < 50000) {
            const node = walker.currentNode;
            totalChars += node.nodeValue.length;
            if (totalChars > MAX_TEXT_CHARS) break;
            nodes.push(node);
        }
        const found = window.DocxSearch.findMatches(nodes, needle, MAX_MATCHES);
        totalMatches = found.total;
        matchesTruncated = found.truncated;
        for (const entry of found.matches.slice().reverse()) {
            const group = [];
            for (const rangeInfo of entry.ranges.slice().reverse()) {
                const node = rangeInfo.node;
                if (!node.parentNode || rangeInfo.end > node.nodeValue.length) continue;
                const range = document.createRange();
                range.setStart(node, rangeInfo.start);
                range.setEnd(node, rangeInfo.end);
                const mark = document.createElement('mark');
                mark.className = 'docx-highlight';
                try {
                    range.surroundContents(mark);
                    group.unshift(mark);
                } catch (_) { /* Text-only ranges should be surroundable. */ }
            }
            entry.marks = group;
        }
        matches = found.matches.map(entry => entry.marks || []).filter(group => group.length > 0);
        matchIndex = matches.length ? 0 : -1;
        if (matches.length) activateMatch(0, false);
        send('onSearchResults', { total: found.total, current: matches.length ? 1 : 0, truncated: found.truncated });
    }

    function activateMatch(index, scroll) {
        matches.forEach(group => group.forEach(mark => mark.classList.remove('docx-highlight-active')));
        if (!matches.length) return;
        matchIndex = (index + matches.length) % matches.length;
        const group = matches[matchIndex];
        group.forEach(mark => mark.classList.add('docx-highlight-active'));
        const mark = group[0];
        if (scroll && mark) {
            const rect = mark.getBoundingClientRect();
            els.scroller.scrollTo({ top: Math.max(0, els.scroller.scrollTop + rect.top - 80), behavior: 'smooth' });
            if (rect.width * rect.height <= 0) mark.scrollIntoView({ block: 'center' });
        }
        send('onSearchResults', { total: totalMatches, current: matchIndex + 1, truncated: matchesTruncated });
    }

    function rememberFitScrollProgress() {
        if (!readySent || !els.scroller || Math.abs(fitViewportWidth() - lastFitViewportWidth) >= 1) return;
        const bounds = contentScrollBounds();
        const range = Math.max(0, bounds.maxTop - bounds.minTop);
        lastKnownScrollRatio = range > 0 ? Math.min(1, Math.max(0, (els.scroller.scrollTop - bounds.minTop) / range)) : 0;
    }

    let scrollReportScheduled = false;
    function configureScrollReporting() {
        els.scroller.addEventListener('scroll', () => {
            clampUnzoomedScrollerBounds();
            rememberFitScrollProgress();
            if (scrollReportScheduled) return;
            scrollReportScheduled = true;
            requestAnimationFrame(() => {
                scrollReportScheduled = false;
                reportScrollProgress();
            });
        }, { passive: true });
    }

    function fitViewportWidth() {
        return Math.max(1, els.scroller && els.scroller.clientWidth ||
            document.documentElement.clientWidth || window.innerWidth || 1);
    }

    function applyFitToWidth(viewportWidth) {
        const pages = Array.from(els.document.querySelectorAll('.docx, section.docx'));
        if (!pages.length) return null;
        if (!(pageNaturalWidth > 0)) pageNaturalWidth = Math.max(...pages.map(page => page.offsetWidth));
        const fit = window.DocxViewportFit.calculate(viewportWidth, pageNaturalWidth, 12);
        if (!fit) return null;
        els.document.style.transform = 'none';
        els.document.style.marginBottom = '0px';
        const rootRect = els.document.getBoundingClientRect();
        const pageRect = pages[0].getBoundingClientRect();
        const scrollerRect = els.scroller.getBoundingClientRect();
        const targetLeft = scrollerRect.left + 12;
        const translateX = targetLeft - (rootRect.left + (pageRect.left - rootRect.left) * fit.fitScale);
        const contentHeight = els.document.scrollHeight;
        els.document.style.transformOrigin = 'top left';
        els.document.style.transform = `translateX(${translateX}px) scale(${fit.fitScale})`;
        els.document.style.marginBottom = `${contentHeight * (fit.fitScale - 1)}px`;
        return fit.fitScale;
    }

    function applyInitialFit() {
        if (printMode) return 1;
        const viewportWidth = fitViewportWidth();
        if (!applyFitToWidth(viewportWidth)) throw new Error('FIT_TO_WIDTH_UNAVAILABLE');
        lastFitViewportWidth = viewportWidth;
        fitScale = 1;
        return fitScale;
    }

    function alignFittedPageToGutter() {
        const page = els.document.querySelector('.docx, section.docx');
        if (!page) return;
        const fitTransform = els.document.style.transform.match(/^translateX\((-?[0-9.]+)px\) scale\(([0-9.]+)\)$/);
        if (!fitTransform) return;
        const targetLeft = els.scroller.getBoundingClientRect().left + 12;
        const delta = targetLeft - page.getBoundingClientRect().left;
        if (Math.abs(delta) > 0.5) {
            const translateX = Number(fitTransform[1]) + delta;
            els.document.style.transform = `translateX(${translateX}px) scale(${fitTransform[2]})`;
        }
    }

    function recalculateFitToWidth() {
        if (printMode || !readySent) return false;
        if (fitReflowTimer) clearTimeout(fitReflowTimer);
        fitReflowTimer = window.setTimeout(() => {
            fitReflowTimer = 0;
            if (!readySent || !els.scroller || !els.document) return;
            const viewportWidth = fitViewportWidth();
            if (Math.abs(viewportWidth - lastFitViewportWidth) < 1) return;
            const scrollRatio = lastKnownScrollRatio;
            const appliedScale = applyFitToWidth(viewportWidth);
            if (!appliedScale) return;
            lastFitViewportWidth = viewportWidth;
            if (zoomAnchorInitialized) refreshZoomAnchorMetrics();
            els.scroller.scrollLeft = zoomAnchorInitialized ? zoomBaseScrollLeft : 0;
            requestAnimationFrame(() => {
                alignFittedPageToGutter();
                requestAnimationFrame(() => {
                    if (!els.scroller || !els.scroller.isConnected) return;
                    if (zoomAnchorInitialized) refreshZoomAnchorMetrics();
                    const bounds = contentScrollBounds();
                    const newRange = Math.max(0, bounds.maxTop - bounds.minTop);
                    els.scroller.scrollTop = bounds.minTop + scrollRatio * newRange;
                    lastKnownScrollRatio = scrollRatio;
                    window.__docxFitReflowCount = (window.__docxFitReflowCount || 0) + 1;
                    window.__docxLastFitReflow = { viewportWidth, fitScale: appliedScale, scrollRatio };
                });
            });
        }, 80);
        return true;
    }

    function observeViewportWidth() {
        if (printMode || fitResizeObserver || typeof ResizeObserver === 'undefined') return;
        fitResizeObserver = new ResizeObserver(() => recalculateFitToWidth());
        fitResizeObserver.observe(els.scroller);
    }

    function stopZoomAnchorCorrection() {
        if (window.__docxDoubleTapZoomActive && window.__docxZoomCorrectionStartedAt) {
            window.__docxZoomCorrectionStop = {
                frames: window.__docxZoomCorrectionFrames || 0,
                durationMs: performance.now() - window.__docxZoomCorrectionStartedAt
            };
        }
        if (zoomAnchorFrame) cancelAnimationFrame(zoomAnchorFrame);
        zoomAnchorFrame = 0;
        if (els.document) els.document.classList.remove('docx-zooming');
    }

    function startZoomAnchorCorrection(anchorX, anchorY, tapX, tapY, density) {
        stopZoomAnchorCorrection();
        if (!els.scroller || !els.document) return false;
        els.document.classList.add('docx-zooming');
        const correct = () => {
            if (!window.__docxDoubleTapZoomActive || !els.scroller.isConnected || !els.document.isConnected) {
                stopZoomAnchorCorrection();
                return;
            }
            const viewport = window.visualViewport;
            if (viewport && viewport.scale > 0) {
                const documentRect = els.document.getBoundingClientRect();
                const scrollerRect = els.scroller.getBoundingClientRect();
                const x = tapX / (density * viewport.scale) + viewport.offsetLeft - (documentRect.left - scrollerRect.left);
                const y = tapY / (density * viewport.scale) + viewport.offsetTop - (documentRect.top - scrollerRect.top);
                const dx = anchorX - x;
                const dy = anchorY - y;
                if (Math.abs(dx) > 0.5 || Math.abs(dy) > 0.5) {
                    els.scroller.scrollLeft += dx;
                    els.scroller.scrollTop += dy;
                }
                window.__docxAnchorCorrection = {
                    x, y, dx, dy, scrollLeft: els.scroller.scrollLeft, scrollTop: els.scroller.scrollTop,
                    maxScrollTop: els.scroller.scrollHeight - els.scroller.clientHeight, scale: viewport.scale
                };
                window.__docxZoomCorrectionFrames = (window.__docxZoomCorrectionFrames || 0) + 1;
            }
            zoomAnchorFrame = requestAnimationFrame(correct);
        };
        window.__docxZoomCorrectionFrames = 0;
        window.__docxZoomCorrectionStartedAt = performance.now();
        zoomAnchorFrame = requestAnimationFrame(correct);
        return true;
    }

    function prepareForPrint() {
        printMode = true;
        if (fitResizeObserver) {
            fitResizeObserver.disconnect();
            fitResizeObserver = null;
        }
        if (fitReflowTimer) clearTimeout(fitReflowTimer);
        fitReflowTimer = 0;
        stopZoomAnchorCorrection();
        if (els.scroller) {
            zoomAnchorInitialized = false;
            els.scroller.classList.remove('zoom-anchor-space');
            els.scroller.scrollLeft = 0;
            els.scroller.scrollTop = 0;
        }
        const viewportMeta = document.getElementById('docx-viewport');
        if (viewportMeta) {
            viewportMeta.content = 'width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no';
        }
        document.documentElement.classList.add('print-prepared');
        if (els.document) {
            for (const property of ['transform', 'transform-origin', 'width', 'max-width', 'margin', 'margin-bottom']) {
                els.document.style.removeProperty(property);
            }
            els.document.style.setProperty('transform', 'none', 'important');
            els.document.style.setProperty('width', '100%', 'important');
            els.document.style.setProperty('max-width', '100%', 'important');
            els.document.style.setProperty('margin', '0', 'important');
            els.document.style.setProperty('margin-bottom', '0', 'important');
        }
        const viewport = window.visualViewport;
        const rootRect = els.document && els.document.getBoundingClientRect();
        const page = els.document && els.document.querySelector('.docx, section.docx');
        const pageRect = page && page.getBoundingClientRect();
        const scale = viewport && viewport.scale || 1;
        const viewportWidth = document.documentElement.clientWidth;
        const rootWidth = rootRect && rootRect.width || 0;
        const pageWidth = pageRect && pageRect.width || 0;
        return {
            ready: scale >= 0.99 && scale <= 1.01 && rootWidth > 0 && pageWidth > 0,
            scale, viewportWidth, rootWidth, pageWidth,
            transform: els.document ? getComputedStyle(els.document).transform : 'missing'
        };
    }

    async function readDocumentStream(response, generation) {
        const total = Math.max(0, Number(response.headers.get('content-length') || 0));
        if (total > MAX_BYTES) throw new Error('RESOURCE_LIMIT_EXCEEDED');
        const reader = response.body && response.body.getReader ? response.body.getReader() : null;
        if (!reader) {
            const fallback = await response.arrayBuffer();
            if (fallback.byteLength > MAX_BYTES) throw new Error('RESOURCE_LIMIT_EXCEEDED');
            send('onProgress', { generation, loaded: fallback.byteLength, total: fallback.byteLength });
            return fallback;
        }

        const target = total > 0 ? new Uint8Array(total) : null;
        const chunks = [];
        let loaded = 0;
        while (true) {
            const next = await reader.read();
            if (next.done) break;
            const chunk = next.value;
            loaded += chunk.byteLength;
            if (loaded > MAX_BYTES || (target && loaded > target.byteLength)) {
                await reader.cancel();
                throw new Error(loaded > MAX_BYTES ? 'RESOURCE_LIMIT_EXCEEDED' : 'LOAD_LENGTH_MISMATCH');
            }
            if (target) target.set(chunk, loaded - chunk.byteLength);
            else chunks.push(chunk);
            status(total > 0 ? `Loading document… ${Math.floor(loaded * 100 / total)}%` : 'Loading document…');
            send('onProgress', { generation, loaded, total });
        }
        if (target) return target.slice(0, loaded).buffer;
        const combined = new Uint8Array(loaded);
        let offset = 0;
        chunks.forEach(chunk => { combined.set(chunk, offset); offset += chunk.byteLength; });
        return combined.buffer;
    }

    function load(fileUrl, generation) {
        if (generation === lastLoadGeneration) return loadPromise;
        lastLoadGeneration = generation;
        renderId = generation;
        readySent = false;
        pageNaturalWidth = 0;
        lastFitViewportWidth = 0;
        lastKnownScrollRatio = 0;
        zoomAnchorInitialized = false;
        zoomBaseScrollLeft = 0;
        zoomPadTop = 0;
        zoomPadBottom = 0;
        window.__docxInitialZoomMetrics = null;
        if (els.scroller) {
            els.scroller.classList.remove('zoom-anchor-space');
            els.scroller.scrollLeft = 0;
            els.scroller.scrollTop = 0;
        }
        els.document.replaceChildren();
        clearHighlights();
        loadPromise = loadDocument(fileUrl, generation);
        return loadPromise;
    }

    async function renderOnce(buffer, generation, options) {
        const render = renderQueue.then(async () => {
            if (generation !== renderId) return false;
            els.document.replaceChildren();
            await window.docx.renderAsync(buffer, els.document, undefined, options);
            if (generation !== renderId) {
                els.document.replaceChildren();
                return false;
            }
            return true;
        });
        renderQueue = render.catch(() => {});
        return render;
    }

    async function loadDocument(fileUrl, generation) {
        status('Loading document…');
        if (!window.JSZip || !window.docx || typeof window.docx.renderAsync !== 'function') throw new Error('RENDERER_UNAVAILABLE');
        const response = await fetch(fileUrl);
        if (generation !== renderId) return;
        if (!response.ok) throw new Error('LOAD_FAILED_' + response.status);
        let buffer = await readDocumentStream(response, generation);
        if (generation !== renderId) return;
        if (buffer.byteLength > MAX_BYTES) throw new Error('RESOURCE_LIMIT_EXCEEDED');
        status('Preparing document…');
        try {
            const archive = await JSZip.loadAsync(buffer, { checkCRC32: false });
            if (generation !== renderId) return;
            const entries = Object.keys(archive.files);
            if (!archive.file('[Content_Types].xml') || !archive.file('word/document.xml')) throw new Error('INVALID_PACKAGE');
            if (entries.length > 20000) throw new Error('RESOURCE_LIMIT_EXCEEDED');
            const core = archive.file('word/document.xml');
            const declaredXmlSize = core && core._data && Number(core._data.uncompressedSize);
            if (Number.isFinite(declaredXmlSize) && declaredXmlSize > MAX_TEXT_CHARS * 8) throw new Error('RESOURCE_LIMIT_EXCEEDED');
            let xml = await core.async('string');
            const xmlLen = xml.length;
            xml = '';
            if (generation !== renderId) return;
            if (xmlLen > MAX_TEXT_CHARS * 8) throw new Error('RESOURCE_LIMIT_EXCEEDED');
        } catch (error) {
            if (/INVALID_PACKAGE|RESOURCE_LIMIT/.test(String(error && error.message))) throw error;
            throw new Error('INVALID_PACKAGE');
        }
        status('Rendering pages…');
        const options = {
            className: 'docx', inWrapper: true, ignoreWidth: false, ignoreHeight: false,
            ignoreFonts: false, breakPages: true, ignoreLastRenderedPageBreak: false,
            experimental: true, trimXmlDeclaration: true, useBase64URL: true,
            renderHeaders: true, renderFooters: true, renderFootnotes: true,
            renderEndnotes: true, renderComments: false, renderChanges: false,
            renderAltChunks: false, debug: false
        };
        try {
            const rendered = await renderOnce(buffer, generation, options);
            buffer = null;
            if (!rendered) return;
        } catch (_) {
            buffer = null;
            throw new Error('RENDER_FAILED');
        }
        const wrappers = els.document.querySelectorAll('.docx-wrapper').length;
        if (wrappers !== 1) throw new Error(wrappers === 0 ? 'EMPTY_DOCUMENT_WITHOUT_WRAPPER' : 'DUPLICATE_DOCUMENT_WRAPPERS');
        status('Laying out pages…');
        await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)));
        if (!pageCount()) throw new Error('EMPTY_DOCUMENT_WITHOUT_PAGES');
        const targetScale = applyInitialFit();
        const deadline = Date.now() + 3500;
        let stableFitFrames = 0;
        const verify = () => {
            if (generation !== renderId || readySent) return;
            const currentScale = window.visualViewport ? window.visualViewport.scale : 1;
            if (!printMode && Math.abs(currentScale - targetScale) > 0.03) {
                stableFitFrames = 0;
            } else {
                stableFitFrames++;
            }
            if (stableFitFrames >= 2 && visibleContent()) reportReady(generation);
            else if (Date.now() < deadline) requestAnimationFrame(verify);
            else throwFailure(!printMode && Math.abs(currentScale - targetScale) > 0.03
                ? 'LAYOUT_FAILED_FIT_TO_WIDTH'
                : 'LAYOUT_FAILED_NOT_VISIBLE');
        };
        requestAnimationFrame(verify);
    }

    function throwFailure(code) {
        status('This document could not be displayed. Try opening it again or printing it.', true);
        send('onFailure', { generation: renderId, code, detail: code });
    }

    function runFromUrl() {
        const params = new URLSearchParams(location.search);
        printMode = params.get('print') === '1';
        if (params.get('dark') === '1') document.documentElement.classList.add('dark');
        const path = params.get('file');
        const generation = Number(params.get('generation') || 1);
        if (!path) { throwFailure('LOAD_FAILED_MISSING_FILE'); return; }
        load(path, generation).catch(error => {
            if (generation === renderId) throwFailure(String(error && error.message || error || 'LOAD_FAILED'));
        });
    }

    window.DocxViewer = {
        search(query) { search(query); },
        next() { if (matches.length) activateMatch(matchIndex + 1, true); },
        previous() { if (matches.length) activateMatch(matchIndex - 1, true); },
        goToPage(index) {
            const pages = els.document.querySelectorAll('.docx, section.docx');
            const page = pages[Math.max(0, Math.min(pages.length - 1, Number(index) || 0))];
            if (page) els.scroller.scrollTo({ top: els.scroller.scrollTop + page.getBoundingClientRect().top - els.scroller.getBoundingClientRect().top, behavior: 'smooth' });
        },
        scrollToFraction(fraction) {
            if (!els.scroller || !readySent) return;
            const clamped = Math.min(1, Math.max(0, Number(fraction) || 0));
            const bounds = contentScrollBounds();
            const span = Math.max(0, bounds.maxTop - bounds.minTop);
            els.scroller.scrollTo({ top: bounds.minTop + clamped * span, behavior: 'instant' });
            rememberFitScrollProgress();
            reportScrollProgress();
        },
        initZoomAnchorSpace() {
            return initZoomAnchorSpace();
        },
        syncZoomAnchorSpace() {
            const v = window.visualViewport;
            const baseFit = window.__docxNativeFitScale || fitScale || 1;
            if (window.__docxDoubleTapZoomActive || !els.scroller || !els.document || !v) return;
            if (!zoomAnchorInitialized && !printMode) {
                initZoomAnchorSpace();
                return;
            }
            if (v.scale <= baseFit * 1.05) {
                clampUnzoomedScrollerBounds();
            }
        },
        applyFocalZoom(anchorX, anchorY, tapX, tapY, density, target) {
            window.__docxDoubleTapZoomActive = true;
            const s = els.scroller;
            const d = els.document;
            const v = window.visualViewport;
            if (!s || !d || !v) {
                window.__docxDoubleTapZoomActive = false;
                return;
            }
            if (!zoomAnchorInitialized) {
                initZoomAnchorSpace();
            }
            let stable = 0;
            let tries = 0;
            let correctedOnce = false;
            let staleRereadOnce = false;
            window.__docxZoomCorrectionFrames = 0;
            function readFocalDelta() {
                const r = d.getBoundingClientRect();
                const sr = s.getBoundingClientRect();
                const scale = v.scale > 0 ? v.scale : 1;
                const x = tapX / (density * scale) + v.offsetLeft - (r.left - sr.left);
                const y = tapY / (density * scale) + v.offsetTop - (r.top - sr.top);
                return { scale, x, y, dx: anchorX - x, dy: anchorY - y };
            }
            function applyClampedScroll(dx, dy) {
                const maxLeft = Math.max(0, s.scrollWidth - s.clientWidth);
                const maxTop = Math.max(0, s.scrollHeight - s.clientHeight);
                s.scrollLeft = Math.max(0, Math.min(maxLeft, s.scrollLeft + dx));
                s.scrollTop = Math.max(0, Math.min(maxTop, s.scrollTop + dy));
            }
            function settle() {
                const m = readFocalDelta();
                window.__docxAnchorCorrection = {
                    x: m.x, y: m.y, dx: m.dx, dy: m.dy,
                    scrollLeft: s.scrollLeft, scrollTop: s.scrollTop,
                    maxScrollTop: s.scrollHeight - s.clientHeight, scale: m.scale
                };
                window.__docxZoomCorrectionFrames = (window.__docxZoomCorrectionFrames || 0) + 1;
                if (Math.abs(m.scale - target) > Math.max(0.05, target * 0.03)) {
                    stable = 0;
                    if (tries++ < 24) {
                        requestAnimationFrame(settle);
                    } else {
                        window.__docxDoubleTapZoomActive = false;
                    }
                    return;
                }
                const viewportH = Math.max(1, s.clientHeight || window.innerHeight || 1);
                if (!correctedOnce) {
                    if (!staleRereadOnce && Math.abs(m.dy) > viewportH * 0.40) {
                        staleRereadOnce = true;
                        void s.offsetHeight;
                        requestAnimationFrame(settle);
                        return;
                    }
                    applyClampedScroll(m.dx, m.dy);
                    correctedOnce = true;
                    stable = 0;
                    if (tries++ < 24) {
                        requestAnimationFrame(settle);
                        return;
                    }
                }
                if (Math.abs(m.dx) <= 1.0 && Math.abs(m.dy) <= 1.0) {
                    stable++;
                } else if (tries < 24) {
                    applyClampedScroll(m.dx, m.dy);
                    stable = 0;
                }
                if (stable < 3 && tries++ < 24) {
                    requestAnimationFrame(settle);
                    return;
                }
                window.__docxDoubleTapZoomActive = false;
            }
            requestAnimationFrame(settle);
        },
        prepareZoomOut(anchorX, anchorY, tapX, tapY, density, target) {
            const v = window.visualViewport;
            const scale = v && v.scale > 0 ? v.scale : 1;
            if (Math.abs(scale - target) > Math.max(0.05, target * 0.05)) {
                return { ready: false };
            }
            const s = els.scroller;
            const d = els.document;
            if (!s || !d || !v) {
                return { ready: true, sx1: tapX, sy1: tapY };
            }
            if (!zoomAnchorInitialized) initZoomAnchorSpace();
            const bounds = contentScrollBounds();
            s.scrollLeft = zoomBaseScrollLeft;
            const r = d.getBoundingClientRect();
            const sr = s.getBoundingClientRect();
            const curY = tapY / (density * scale) + v.offsetTop - (r.top - sr.top);
            s.scrollTop = Math.max(bounds.minTop, Math.min(bounds.maxTop, s.scrollTop + (anchorY - curY)));
            const r1 = d.getBoundingClientRect();
            const sr1 = s.getBoundingClientRect();
            return {
                ready: true,
                sx1: ((r1.left - sr1.left) + anchorX - v.offsetLeft) * (density * scale),
                sy1: ((r1.top - sr1.top) + anchorY - v.offsetTop) * (density * scale)
            };
        },
        clearSearch() { clearHighlights(); send('onSearchResults', { total: 0, current: 0, truncated: false }); },
        recalculateFitToWidth() { return recalculateFitToWidth(); },
        startZoomAnchorCorrection(anchorX, anchorY, tapX, tapY, density) {
            return startZoomAnchorCorrection(anchorX, anchorY, tapX, tapY, density);
        },
        stopZoomAnchorCorrection() { stopZoomAnchorCorrection(); },
        prepareForPrint() { return prepareForPrint(); },
        setTheme(dark, paper, pagePaper, ink, edge) {
            const root = document.documentElement;
            root.classList.toggle('dark', !!dark);
            for (const [name, value] of [['--paper', paper], ['--page-paper', pagePaper], ['--ink', ink], ['--page-ink', ink], ['--edge', edge], ['--page-edge', edge]]) {
                if (typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value)) root.style.setProperty(name, value);
            }
        },
        getState() { return { ready: readySent, pages: pageCount(), zoom: window.visualViewport ? window.visualViewport.scale : 1, fitScale, nativeFitScale: window.__docxNativeFitScale || fitScale, scrollRatio: lastKnownScrollRatio }; }
    };

    document.addEventListener('DOMContentLoaded', () => {
        els.scroller = document.getElementById('scroller');
        els.stage = document.getElementById('stage');
        els.document = document.getElementById('scaled-document');
        els.status = document.getElementById('status');
        configureScrollReporting();
        runFromUrl();
    });
})();
