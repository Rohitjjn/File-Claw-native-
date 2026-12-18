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
    const MAX_ZOOM = 10.0;
    const zoomState = {
        scale: 1,
        tx: 0,
        ty: 0,
        panX: 0,
        panY: 0,
        pinch: null,
        panning: false,
        animTimer: 0
    };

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
        const maxTop = Math.max(0, els.scroller.scrollHeight - els.scroller.clientHeight);
        return { minTop: 0, maxTop };
    }

    function getZoomBounds(scale) {
        const scroller = els.scroller;
        const layer = els.zoomLayer;
        const vw = Math.max(1, scroller ? scroller.clientWidth : (window.innerWidth || 1));
        const vh = Math.max(1, scroller ? scroller.clientHeight : (window.innerHeight || 1));
        const scrollTop = scroller ? scroller.scrollTop : 0;
        const cw = Math.max(vw, layer ? layer.offsetWidth : vw);
        const ch = Math.max(vh, layer ? Math.max(layer.scrollHeight, layer.offsetHeight) : vh);
        return {
            vw,
            vh,
            cw,
            ch,
            scrollTop,
            minTx: Math.min(0, vw - cw * scale),
            maxTx: 0,
            minTy: Math.min(scrollTop, scrollTop + vh - ch * scale),
            maxTy: scrollTop
        };
    }

    function clampZoomTransform(tx, ty, scale) {
        const b = getZoomBounds(scale);
        return {
            tx: Math.max(b.minTx, Math.min(b.maxTx, tx)),
            ty: Math.max(b.minTy, Math.min(b.maxTy, ty)),
            bounds: b
        };
    }

    function applyZoomTransform(animate) {
        const layer = els.zoomLayer;
        if (!layer) return;
        layer.style.transition = animate ? 'transform 200ms cubic-bezier(0.25, 0.1, 0.25, 1)' : 'none';
        if (zoomState.scale <= 1.001 && Math.abs(zoomState.tx) < 0.5 && Math.abs(zoomState.ty) < 0.5) {
            layer.style.transform = 'none';
            layer.style.touchAction = 'pan-y';
        } else {
            layer.style.transform = `translate(${zoomState.tx}px, ${zoomState.ty}px) scale(${zoomState.scale})`;
            layer.style.touchAction = 'none';
        }
    }

    function resetZoomImmediate(targetScrollTop) {
        if (zoomState.animTimer) {
            clearTimeout(zoomState.animTimer);
            zoomState.animTimer = 0;
        }
        zoomState.pinch = null;
        zoomState.panning = false;
        zoomState.scale = 1;
        zoomState.tx = 0;
        zoomState.ty = 0;
        applyZoomTransform(false);
        if (els.scroller && typeof targetScrollTop === 'number' && Number.isFinite(targetScrollTop)) {
            const maxTop = Math.max(0, els.scroller.scrollHeight - els.scroller.clientHeight);
            els.scroller.scrollTop = Math.max(0, Math.min(maxTop, targetScrollTop));
        }
        send('onZoomScaleChanged', { scale: 1 });
    }

    function doubleTapAt(tapCssX, tapCssY, requestedTarget) {
        if (printMode || !readySent || !els.scroller || !els.zoomLayer) return zoomState.scale;
        if (zoomState.animTimer) {
            clearTimeout(zoomState.animTimer);
            zoomState.animTimer = 0;
        }
        const b = getZoomBounds(zoomState.scale);
        const cx = (tapCssX - zoomState.tx) / zoomState.scale;
        const cy = (tapCssY - (zoomState.ty - b.scrollTop)) / zoomState.scale;
        const target = Math.max(1, Math.min(MAX_ZOOM, Number(requestedTarget) || (zoomState.scale < 1.5 ? 4.0 : 1.0)));

        if (target <= 1.02) {
            const maxScroll1x = Math.max(0, b.ch - b.vh);
            const targetScrollTop = Math.max(0, Math.min(maxScroll1x, cy - tapCssY));
            zoomState.scale = 1;
            zoomState.tx = 0;
            zoomState.ty = b.scrollTop - targetScrollTop;
            applyZoomTransform(true);
            zoomState.animTimer = window.setTimeout(() => {
                zoomState.animTimer = 0;
                resetZoomImmediate(targetScrollTop);
                reportScrollProgress();
            }, 215);
            send('onZoomScaleChanged', { scale: 1 });
            return 1;
        }

        const rawTx = tapCssX - cx * target;
        const rawTy = tapCssY + b.scrollTop - cy * target;
        const clamped = clampZoomTransform(rawTx, rawTy, target);
        zoomState.scale = target;
        zoomState.tx = clamped.tx;
        zoomState.ty = clamped.ty;
        applyZoomTransform(true);
        zoomState.animTimer = window.setTimeout(() => {
            zoomState.animTimer = 0;
            applyZoomTransform(false);
        }, 215);
        send('onZoomScaleChanged', { scale: target });
        return target;
    }

    function installZoomTouchHandlers() {
        if (!els.scroller || els.scroller.__docxZoomInstalled) return;
        els.scroller.__docxZoomInstalled = true;

        els.scroller.addEventListener('touchstart', e => {
            if (printMode || !readySent || !els.zoomLayer) return;
            if (zoomState.animTimer) {
                clearTimeout(zoomState.animTimer);
                zoomState.animTimer = 0;
                applyZoomTransform(false);
            }
            if (e.touches.length === 2) {
                e.preventDefault();
                const sr = els.scroller.getBoundingClientRect();
                const t0 = e.touches[0], t1 = e.touches[1];
                const mx = (t0.clientX + t1.clientX) / 2 - sr.left;
                const my = (t0.clientY + t1.clientY) / 2 - sr.top;
                const dist = Math.hypot(t1.clientX - t0.clientX, t1.clientY - t0.clientY);
                const cx = (mx - zoomState.tx) / zoomState.scale;
                const cy = (my - (zoomState.ty - els.scroller.scrollTop)) / zoomState.scale;
                zoomState.pinch = { dist0: Math.max(10, dist), startScale: zoomState.scale, cx, cy };
                zoomState.panning = false;
                applyZoomTransform(false);
            } else if (e.touches.length === 1 && zoomState.scale > 1.02) {
                zoomState.panning = true;
                zoomState.panX = e.touches[0].clientX;
                zoomState.panY = e.touches[0].clientY;
                applyZoomTransform(false);
            }
        }, { passive: false });

        els.scroller.addEventListener('touchmove', e => {
            if (printMode || !readySent || !els.zoomLayer) return;
            if (e.touches.length === 2 && zoomState.pinch) {
                e.preventDefault();
                const sr = els.scroller.getBoundingClientRect();
                const t0 = e.touches[0], t1 = e.touches[1];
                const mx = (t0.clientX + t1.clientX) / 2 - sr.left;
                const my = (t0.clientY + t1.clientY) / 2 - sr.top;
                const dist = Math.hypot(t1.clientX - t0.clientX, t1.clientY - t0.clientY);
                const nextScale = Math.max(1, Math.min(MAX_ZOOM, zoomState.pinch.startScale * (dist / zoomState.pinch.dist0)));
                const rawTx = mx - zoomState.pinch.cx * nextScale;
                const rawTy = my + els.scroller.scrollTop - zoomState.pinch.cy * nextScale;
                const clamped = clampZoomTransform(rawTx, rawTy, nextScale);
                zoomState.scale = nextScale;
                zoomState.tx = clamped.tx;
                zoomState.ty = clamped.ty;
                applyZoomTransform(false);
                send('onZoomScaleChanged', { scale: zoomState.scale });
            } else if (e.touches.length === 1 && zoomState.panning && zoomState.scale > 1.02) {
                e.preventDefault();
                const dx = e.touches[0].clientX - zoomState.panX;
                const dy = e.touches[0].clientY - zoomState.panY;
                zoomState.panX = e.touches[0].clientX;
                zoomState.panY = e.touches[0].clientY;
                const clamped = clampZoomTransform(zoomState.tx + dx, zoomState.ty + dy, zoomState.scale);
                zoomState.tx = clamped.tx;
                zoomState.ty = clamped.ty;
                applyZoomTransform(false);
                reportPage();
            }
        }, { passive: false });

        function endTouch(e) {
            if (e.touches.length === 1 && zoomState.pinch) {
                zoomState.pinch = null;
                if (zoomState.scale > 1.02) {
                    zoomState.panning = true;
                    zoomState.panX = e.touches[0].clientX;
                    zoomState.panY = e.touches[0].clientY;
                }
            } else if (e.touches.length === 0) {
                zoomState.pinch = null;
                zoomState.panning = false;
                if (zoomState.scale <= 1.02 && (zoomState.scale !== 1 || zoomState.tx !== 0 || zoomState.ty !== 0)) {
                    resetZoomImmediate(els.scroller.scrollTop - zoomState.ty);
                    reportScrollProgress();
                } else {
                    send('onZoomScaleChanged', { scale: zoomState.scale });
                }
            }
        }
        els.scroller.addEventListener('touchend', endTouch, { passive: true });
        els.scroller.addEventListener('touchcancel', endTouch, { passive: true });
    }

    function reportScrollProgress() {
        if (!els.scroller || !readySent) return;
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
            if (zoomState.scale > 1.02) resetZoomImmediate();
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
            if (zoomState.scale > 1.02) resetZoomImmediate();
            const scrollRatio = lastKnownScrollRatio;
            const appliedScale = applyFitToWidth(viewportWidth);
            if (!appliedScale) return;
            lastFitViewportWidth = viewportWidth;
            els.scroller.scrollLeft = 0;
            requestAnimationFrame(() => {
                alignFittedPageToGutter();
                requestAnimationFrame(() => {
                    if (!els.scroller || !els.scroller.isConnected) return;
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

    function prepareForPrint() {
        printMode = true;
        if (fitResizeObserver) {
            fitResizeObserver.disconnect();
            fitResizeObserver = null;
        }
        if (fitReflowTimer) clearTimeout(fitReflowTimer);
        fitReflowTimer = 0;
        resetZoomImmediate(0);
        if (els.scroller) {
            els.scroller.scrollLeft = 0;
            els.scroller.scrollTop = 0;
        }
        const viewportMeta = document.getElementById('docx-viewport');
        if (viewportMeta) {
            viewportMeta.content = 'width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no';
        }
        document.documentElement.classList.add('print-prepared');
        if (els.zoomLayer) {
            els.zoomLayer.style.setProperty('transform', 'none', 'important');
            els.zoomLayer.style.setProperty('padding', '0', 'important');
        }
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
        resetZoomImmediate(0);
        if (els.scroller) {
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
            if (zoomState.scale > 1.02) resetZoomImmediate();
            const pages = els.document.querySelectorAll('.docx, section.docx');
            const page = pages[Math.max(0, Math.min(pages.length - 1, Number(index) || 0))];
            if (page) els.scroller.scrollTo({ top: els.scroller.scrollTop + page.getBoundingClientRect().top - els.scroller.getBoundingClientRect().top, behavior: 'smooth' });
        },
        scrollToFraction(fraction) {
            if (!els.scroller || !readySent) return;
            if (zoomState.scale > 1.02) resetZoomImmediate();
            const clamped = Math.min(1, Math.max(0, Number(fraction) || 0));
            const bounds = contentScrollBounds();
            const span = Math.max(0, bounds.maxTop - bounds.minTop);
            els.scroller.scrollTo({ top: bounds.minTop + clamped * span, behavior: 'instant' });
            rememberFitScrollProgress();
            reportScrollProgress();
        },
        doubleTapAt(tapCssX, tapCssY, targetZoom) {
            return doubleTapAt(Number(tapCssX) || 0, Number(tapCssY) || 0, targetZoom);
        },
        clearSearch() { clearHighlights(); send('onSearchResults', { total: 0, current: 0, truncated: false }); },
        recalculateFitToWidth() { return recalculateFitToWidth(); },
        prepareForPrint() { return prepareForPrint(); },
        setTheme(dark, paper, pagePaper, ink, edge) {
            const root = document.documentElement;
            root.classList.toggle('dark', !!dark);
            for (const [name, value] of [['--paper', paper], ['--page-paper', pagePaper], ['--ink', ink], ['--page-ink', ink], ['--edge', edge], ['--page-edge', edge]]) {
                if (typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value)) root.style.setProperty(name, value);
            }
        },
        getState() { return { ready: readySent, pages: pageCount(), zoom: zoomState.scale, fitScale, nativeFitScale: window.__docxNativeFitScale || fitScale, scrollRatio: lastKnownScrollRatio }; }
    };

    document.addEventListener('DOMContentLoaded', () => {
        els.scroller = document.getElementById('scroller');
        els.stage = document.getElementById('stage');
        els.zoomLayer = document.getElementById('zoom-layer');
        els.document = document.getElementById('scaled-document');
        els.status = document.getElementById('status');
        configureScrollReporting();
        installZoomTouchHandlers();
        runFromUrl();
    });
})();
