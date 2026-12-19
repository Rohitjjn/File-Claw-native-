package com.example.ui.screens

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

import com.example.core.text.FencedCodeParser
import com.example.core.text.FencedCodeSegment

/** Shared, local-only controls injected into the generated TXT and Markdown preview documents. */
internal val DocumentPreviewScript = """
    <script>
      var searchMatches = [];
      var currentMatchIdx = -1;
      var totalSearchMatches = 0;
      var searchMatchesTruncated = false;
      var maxSearchHighlights = 1000;

      function searchCountChanged() {
        if (window.Android && window.Android.onSearchResultCount) {
          window.Android.onSearchResultCount(totalSearchMatches, currentMatchIdx, searchMatchesTruncated);
        }
      }

      function clearSearch() {
        var root = document.getElementById('document-content') || document.body;
        root.querySelectorAll('mark.search-highlight').forEach(function (mark) {
          var parent = mark.parentNode;
          if (parent) {
            parent.replaceChild(document.createTextNode(mark.textContent || ''), mark);
            parent.normalize();
          }
        });
        searchMatches = [];
        currentMatchIdx = -1;
        totalSearchMatches = 0;
        searchMatchesTruncated = false;
      }

      function findIgnoreCase(lowerText, query, fromIndex) {
        return lowerText.indexOf(query, Math.max(0, fromIndex));
      }

      function highlightSearchMatch(index) {
        if (!searchMatches.length) {
          currentMatchIdx = -1;
          searchCountChanged();
          return -1;
        }
        currentMatchIdx = (index + searchMatches.length) % searchMatches.length;
        searchMatches.forEach(function (mark, i) {
          mark.className = i === currentMatchIdx
            ? 'search-highlight search-highlight-active'
            : 'search-highlight';
        });
        if (typeof textZoomState !== 'undefined' && textZoomState.scale > 1.02) {
          resetTextZoomImmediate();
        }
        searchMatches[currentMatchIdx].scrollIntoView({ behavior: 'smooth', block: 'center' });
        searchCountChanged();
        return currentMatchIdx + 1;
      }

      function searchWord(rawQuery) {
        clearSearch();
        var query = String(rawQuery || '').trim().toLowerCase();
        var root = document.getElementById('document-content') || document.body;
        if (!query) {
          searchCountChanged();
          return 0;
        }

        var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
          acceptNode: function (node) {
            var parent = node.parentElement;
            if (!parent || !node.nodeValue) return NodeFilter.FILTER_REJECT;
            if (parent.closest('script,style,button,.code-header,mark.search-highlight')) return NodeFilter.FILTER_REJECT;
            return NodeFilter.FILTER_ACCEPT;
          }
        });
        var nodes = [];
        while (walker.nextNode()) nodes.push(walker.currentNode);

        nodes.forEach(function (node) {
          var text = node.nodeValue || '';
          var lowerText = text.toLowerCase();
          var cursor = 0;
          var first = findIgnoreCase(lowerText, query, cursor);
          if (first < 0) return;
          var fragment = document.createDocumentFragment();
          while (first >= 0) {
            totalSearchMatches++;
            fragment.appendChild(document.createTextNode(text.slice(cursor, first)));
            if (searchMatches.length < maxSearchHighlights) {
              var mark = document.createElement('mark');
              mark.className = 'search-highlight';
              mark.textContent = text.slice(first, first + query.length);
              fragment.appendChild(mark);
              searchMatches.push(mark);
            }
            cursor = first + query.length;
            first = findIgnoreCase(lowerText, query, cursor);
          }
          fragment.appendChild(document.createTextNode(text.slice(cursor)));
          if (node.parentNode) node.parentNode.replaceChild(fragment, node);
        });

        searchMatchesTruncated = totalSearchMatches > searchMatches.length;
        if (searchMatches.length) highlightSearchMatch(0);
        else searchCountChanged();
        return totalSearchMatches;
      }

      function nextSearchMatch() {
        return searchMatches.length ? highlightSearchMatch(currentMatchIdx + 1) : 0;
      }

      function prevSearchMatch() {
        return searchMatches.length ? highlightSearchMatch(currentMatchIdx - 1) : 0;
      }

      // ---- Outline & Go-to-Line navigation -----------------------------------------
      var lineFlashTimer = null;

      function flashElement(element) {
        if (!element) return;
        try {
          element.classList.remove('line-anchor-flash');
          // Force a reflow so re-triggering restarts the CSS animation.
          void element.offsetWidth;
          element.classList.add('line-anchor-flash');
          if (lineFlashTimer) window.clearTimeout(lineFlashTimer);
          lineFlashTimer = window.setTimeout(function () {
            element.classList.remove('line-anchor-flash');
          }, 1600);
        } catch (e) { /* non-fatal */ }
      }

      // Scrolls to the Nth (0-based) heading element of the rendered document.
      function scrollToHeadingIndex(index) {
        var root = document.getElementById('document-content') || document.body;
        var headings = root.querySelectorAll('h1, h2, h3, h4, h5, h6');
        var target = headings.length ? headings[Math.max(0, parseInt(index, 10) || 0)] : null;
        if (!target) return false;
        if (typeof textZoomState !== 'undefined' && textZoomState.scale > 1.02) {
          resetTextZoomImmediate();
        }
        target.scrollIntoView({ behavior: 'smooth', block: 'start' });
        flashElement(target);
        return true;
      }

      // Scrolls to a source line by walking text nodes and counting newlines.
      // Exact for plain text (pre blocks keep real newlines); approximate for
      // rendered markdown whose block layout collapses blank lines.
      function scrollToLine(targetLine) {
        if (typeof textZoomState !== 'undefined' && textZoomState.scale > 1.02) {
          resetTextZoomImmediate();
        }
        var root = document.getElementById('document-content') || document.body;
        var line = Math.max(1, parseInt(targetLine, 10) || 1);
        var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
          acceptNode: function (node) {
            var parent = node.parentElement;
            if (!parent || !node.nodeValue) return NodeFilter.FILTER_REJECT;
            if (parent.closest && parent.closest('script,style,button,.code-header')) return NodeFilter.FILTER_REJECT;
            return NodeFilter.FILTER_ACCEPT;
          }
        });
        var currentLine = 1;
        var node;
        while ((node = walker.nextNode())) {
          if (currentLine >= line) {
            var range = document.createRange();
            try {
              range.setStart(node, 0);
              range.collapse(true);
              var span = document.createElement('span');
              span.className = 'line-anchor-flash';
              range.insertNode(span);
              span.scrollIntoView({ behavior: 'smooth', block: 'center' });
              window.setTimeout(function () {
                if (span.parentNode) {
                  span.parentNode.replaceChild(document.createTextNode(span.textContent || ''), span);
                  span.parentNode.normalize();
                }
              }, 1600);
            } catch (e) {
              if (node.parentElement) {
                node.parentElement.scrollIntoView({ behavior: 'smooth', block: 'center' });
                flashElement(node.parentElement);
              }
            }
            return true;
          }
          var text = node.nodeValue || '';
          var remaining = line - currentLine;
          var pos = -1;
          for (var i = 0; i < remaining; i++) {
            pos = text.indexOf('\n', pos + 1);
            if (pos < 0) break;
          }
          if (pos >= 0) {
            // The requested line starts inside this node; retry loop targeting it directly.
            var range2 = document.createRange();
            try {
              range2.setStart(node, Math.min(pos + 1, text.length));
              range2.collapse(true);
              var span2 = document.createElement('span');
              span2.className = 'line-anchor-flash';
              range2.insertNode(span2);
              span2.scrollIntoView({ behavior: 'smooth', block: 'center' });
              window.setTimeout(function () {
                if (span2.parentNode) {
                  span2.parentNode.replaceChild(document.createTextNode(span2.textContent || ''), span2);
                  span2.parentNode.normalize();
                }
              }, 1600);
            } catch (e) {
              if (node.parentElement) {
                node.parentElement.scrollIntoView({ behavior: 'smooth', block: 'center' });
                flashElement(node.parentElement);
              }
            }
            return true;
          }
          var matches = text.match(/\n/g);
          currentLine += matches ? matches.length : 0;
        }
        return false;
      }

      // ---- Unified reader-owned #zoom-layer CSS transform controller ----------------
      var MAX_TEXT_ZOOM = 5.0;
      var textZoomState = {
        scale: 1,
        tx: 0,
        ty: 0,
        panX: 0,
        panY: 0,
        pinch: null,
        panning: false,
        animTimer: 0
      };

      function getTextScroller() {
        return document.getElementById('text-scroller');
      }

      function getTextZoomLayer() {
        return document.getElementById('zoom-layer');
      }

      function notifyTextZoomScale(scale) {
        if (window.Android && window.Android.onZoomScaleChanged) {
          window.Android.onZoomScaleChanged(scale);
        }
      }

      function getTextZoomBounds(scale) {
        var scroller = getTextScroller();
        var layer = getTextZoomLayer();
        var vw = Math.max(1, scroller ? scroller.clientWidth : (window.innerWidth || 1));
        var vh = Math.max(1, scroller ? scroller.clientHeight : (window.innerHeight || 1));
        var scrollTop = scroller ? scroller.scrollTop : 0;
        var cw = Math.max(vw, layer ? layer.offsetWidth : vw);
        var ch = Math.max(vh, layer ? Math.max(layer.scrollHeight, layer.offsetHeight) : vh);
        return {
          vw: vw,
          vh: vh,
          cw: cw,
          ch: ch,
          scrollTop: scrollTop,
          minTx: Math.min(0, vw - cw * scale),
          maxTx: 0,
          minTy: Math.min(scrollTop, scrollTop + vh - ch * scale),
          maxTy: scrollTop
        };
      }

      function clampTextZoomTransform(tx, ty, scale) {
        var b = getTextZoomBounds(scale);
        return {
          tx: Math.max(b.minTx, Math.min(b.maxTx, tx)),
          ty: Math.max(b.minTy, Math.min(b.maxTy, ty)),
          bounds: b
        };
      }

      function applyTextZoomTransform(animate) {
        var layer = getTextZoomLayer();
        if (!layer) return;
        layer.style.transition = animate ? 'transform 200ms cubic-bezier(0.25, 0.1, 0.25, 1)' : 'none';
        if (textZoomState.scale <= 1.001 && Math.abs(textZoomState.tx) < 0.5 && Math.abs(textZoomState.ty) < 0.5) {
          layer.style.transform = 'none';
          layer.style.touchAction = 'pan-y';
        } else {
          layer.style.transform = 'translate(' + textZoomState.tx + 'px, ' + textZoomState.ty + 'px) scale(' + textZoomState.scale + ')';
          layer.style.touchAction = 'none';
        }
      }

      function resetTextZoomImmediate(targetScrollTop) {
        if (textZoomState.animTimer) {
          window.clearTimeout(textZoomState.animTimer);
          textZoomState.animTimer = 0;
        }
        textZoomState.pinch = null;
        textZoomState.panning = false;
        textZoomState.scale = 1;
        textZoomState.tx = 0;
        textZoomState.ty = 0;
        applyTextZoomTransform(false);
        var scroller = getTextScroller();
        if (scroller && typeof targetScrollTop === 'number' && isFinite(targetScrollTop)) {
          var maxTop = Math.max(0, scroller.scrollHeight - scroller.clientHeight);
          scroller.scrollTop = Math.max(0, Math.min(maxTop, targetScrollTop));
        }
        notifyTextZoomScale(1);
      }

      function textDoubleTapAt(tapCssX, tapCssY, requestedTarget) {
        var scroller = getTextScroller();
        var layer = getTextZoomLayer();
        if (!scroller || !layer) return textZoomState.scale;
        if (textZoomState.animTimer) {
          window.clearTimeout(textZoomState.animTimer);
          textZoomState.animTimer = 0;
        }
        var b = getTextZoomBounds(textZoomState.scale);
        var cx = (tapCssX - textZoomState.tx) / textZoomState.scale;
        var cy = (tapCssY - (textZoomState.ty - b.scrollTop)) / textZoomState.scale;
        var target = Math.max(1, Math.min(MAX_TEXT_ZOOM, Number(requestedTarget) || (textZoomState.scale < 1.5 ? 2.5 : 1.0)));

        if (target <= 1.02) {
          var maxScroll1x = Math.max(0, b.ch - b.vh);
          var targetScrollTop = Math.max(0, Math.min(maxScroll1x, cy - tapCssY));
          textZoomState.scale = 1;
          textZoomState.tx = 0;
          textZoomState.ty = b.scrollTop - targetScrollTop;
          applyTextZoomTransform(true);
          textZoomState.animTimer = window.setTimeout(function () {
            textZoomState.animTimer = 0;
            resetTextZoomImmediate(targetScrollTop);
            reportDocumentScrollProgress();
          }, 215);
          notifyTextZoomScale(1);
          return 1;
        }

        var rawTx = tapCssX - cx * target;
        var rawTy = tapCssY + b.scrollTop - cy * target;
        var clamped = clampTextZoomTransform(rawTx, rawTy, target);
        textZoomState.scale = target;
        textZoomState.tx = clamped.tx;
        textZoomState.ty = clamped.ty;
        applyTextZoomTransform(true);
        textZoomState.animTimer = window.setTimeout(function () {
          textZoomState.animTimer = 0;
          applyTextZoomTransform(false);
        }, 215);
        notifyTextZoomScale(target);
        return target;
      }

      function installTextZoomTouchHandlers() {
        var scroller = getTextScroller();
        if (!scroller || scroller.__textZoomInstalled) return;
        scroller.__textZoomInstalled = true;

        scroller.addEventListener('touchstart', function (e) {
          if (!getTextZoomLayer()) return;
          if (textZoomState.animTimer) {
            window.clearTimeout(textZoomState.animTimer);
            textZoomState.animTimer = 0;
            applyTextZoomTransform(false);
          }
          if (e.touches.length === 2) {
            e.preventDefault();
            var sr = scroller.getBoundingClientRect();
            var t0 = e.touches[0], t1 = e.touches[1];
            var mx = (t0.clientX + t1.clientX) / 2 - sr.left;
            var my = (t0.clientY + t1.clientY) / 2 - sr.top;
            var dist = Math.hypot(t1.clientX - t0.clientX, t1.clientY - t0.clientY);
            var cx = (mx - textZoomState.tx) / textZoomState.scale;
            var cy = (my - (textZoomState.ty - scroller.scrollTop)) / textZoomState.scale;
            textZoomState.pinch = { dist0: Math.max(10, dist), startScale: textZoomState.scale, cx: cx, cy: cy };
            textZoomState.panning = false;
            applyTextZoomTransform(false);
          } else if (e.touches.length === 1 && textZoomState.scale > 1.02) {
            textZoomState.panning = true;
            textZoomState.panX = e.touches[0].clientX;
            textZoomState.panY = e.touches[0].clientY;
            applyTextZoomTransform(false);
          }
        }, { passive: false });

        scroller.addEventListener('touchmove', function (e) {
          if (!getTextZoomLayer()) return;
          if (e.touches.length === 2 && textZoomState.pinch) {
            e.preventDefault();
            var sr = scroller.getBoundingClientRect();
            var t0 = e.touches[0], t1 = e.touches[1];
            var mx = (t0.clientX + t1.clientX) / 2 - sr.left;
            var my = (t0.clientY + t1.clientY) / 2 - sr.top;
            var dist = Math.hypot(t1.clientX - t0.clientX, t1.clientY - t0.clientY);
            var nextScale = Math.max(1, Math.min(MAX_TEXT_ZOOM, textZoomState.pinch.startScale * (dist / textZoomState.pinch.dist0)));
            var rawTx = mx - textZoomState.pinch.cx * nextScale;
            var rawTy = my + scroller.scrollTop - textZoomState.pinch.cy * nextScale;
            var clamped = clampTextZoomTransform(rawTx, rawTy, nextScale);
            textZoomState.scale = nextScale;
            textZoomState.tx = clamped.tx;
            textZoomState.ty = clamped.ty;
            applyTextZoomTransform(false);
            notifyTextZoomScale(textZoomState.scale);
          } else if (e.touches.length === 1 && textZoomState.panning && textZoomState.scale > 1.02) {
            e.preventDefault();
            var dx = e.touches[0].clientX - textZoomState.panX;
            var dy = e.touches[0].clientY - textZoomState.panY;
            textZoomState.panX = e.touches[0].clientX;
            textZoomState.panY = e.touches[0].clientY;
            var clampedPan = clampTextZoomTransform(textZoomState.tx + dx, textZoomState.ty + dy, textZoomState.scale);
            textZoomState.tx = clampedPan.tx;
            textZoomState.ty = clampedPan.ty;
            applyTextZoomTransform(false);
          }
        }, { passive: false });

        function endTouch(e) {
          if (e.touches.length === 1 && textZoomState.pinch) {
            textZoomState.pinch = null;
            if (textZoomState.scale > 1.02) {
              textZoomState.panning = true;
              textZoomState.panX = e.touches[0].clientX;
              textZoomState.panY = e.touches[0].clientY;
            }
          } else if (e.touches.length === 0) {
            textZoomState.pinch = null;
            textZoomState.panning = false;
            if (textZoomState.scale <= 1.02 && (textZoomState.scale !== 1 || textZoomState.tx !== 0 || textZoomState.ty !== 0)) {
              resetTextZoomImmediate(scroller.scrollTop - textZoomState.ty);
              reportDocumentScrollProgress();
            } else {
              notifyTextZoomScale(textZoomState.scale);
            }
          }
        }
        scroller.addEventListener('touchend', endTouch, { passive: true });
        scroller.addEventListener('touchcancel', endTouch, { passive: true });
      }

      // ---- Browser-style viewer zoom (25% - 500%) ----------------------------------
      function setViewerZoom(percent) {
        var p = parseInt(percent, 10);
        if (isNaN(p)) p = 100;
        p = Math.max(25, Math.min(500, p));
        document.body.style.zoom = (p / 100);
        if (textZoomState.scale > 1.02) {
          var clamped = clampTextZoomTransform(textZoomState.tx, textZoomState.ty, textZoomState.scale);
          textZoomState.tx = clamped.tx;
          textZoomState.ty = clamped.ty;
          applyTextZoomTransform(false);
        }
        reportDocumentScrollProgress();
        return p;
      }

      // ---- Live continuous scroller synchronization ---------------------------------
      var lastReportedScrollAt = 0;
      var pendingScrollReportTimer = null;

      function getScrollMetrics() {
        var scroller = getTextScroller();
        if (scroller) {
          var viewH = Math.max(1, scroller.clientHeight || window.innerHeight || 1);
          var docEl = document.getElementById('document-content');
          var maxScroll = Math.max(0, scroller.scrollHeight - scroller.clientHeight);
          var docH = Math.max(docEl ? docEl.scrollHeight : 0, maxScroll + viewH);
          var fraction = maxScroll > 0
            ? Math.max(0, Math.min(1, scroller.scrollTop / maxScroll))
            : 0;
          var totalPages = Math.max(1, Math.ceil(docH / viewH));
          var currentPage = Math.max(1, Math.min(totalPages, Math.floor(fraction * (totalPages - 1) + 1.0001)));
          return { fraction: fraction, currentPage: currentPage, totalPages: totalPages, maxScroll: maxScroll, minTop: 0 };
        }
        var se = document.scrollingElement || document.documentElement || document.body;
        var scrollTop = Math.max(window.scrollY || 0, se ? se.scrollTop : 0);
        var docH2 = Math.max(
          se ? se.scrollHeight : 0,
          document.body ? document.body.scrollHeight : 0
        );
        var viewH2 = Math.max(1, window.innerHeight || (se ? se.clientHeight : 1) || 1);
        var maxScroll2 = Math.max(0, docH2 - viewH2);
        var fraction2 = maxScroll2 > 0 ? Math.max(0, Math.min(1, scrollTop / maxScroll2)) : 0;
        var totalPages2 = Math.max(1, Math.ceil(docH2 / viewH2));
        var currentPage2 = Math.max(1, Math.min(totalPages2, Math.floor(fraction2 * (totalPages2 - 1) + 1.0001)));
        return { fraction: fraction2, currentPage: currentPage2, totalPages: totalPages2, maxScroll: maxScroll2, minTop: 0 };
      }

      function reportDocumentScrollProgress() {
        if (!window.Android || !window.Android.onDocumentScrollProgress) return;
        var m = getScrollMetrics();
        window.Android.onDocumentScrollProgress(m.fraction, m.currentPage, m.totalPages);
      }

      function scheduleScrollReport() {
        var now = Date.now();
        if (now - lastReportedScrollAt >= 16) {
          lastReportedScrollAt = now;
          reportDocumentScrollProgress();
          return;
        }
        if (pendingScrollReportTimer) return;
        pendingScrollReportTimer = window.setTimeout(function () {
          pendingScrollReportTimer = null;
          lastReportedScrollAt = Date.now();
          reportDocumentScrollProgress();
        }, 16);
      }

      function scrollToDocumentFraction(fraction) {
        if (textZoomState.scale > 1.02) {
          resetTextZoomImmediate();
        }
        var f = Math.max(0, Math.min(1, Number(fraction) || 0));
        var m = getScrollMetrics();
        var scroller = getTextScroller();
        if (scroller) {
          scroller.scrollTop = m.maxScroll * f;
        } else if (m.maxScroll > 0) {
          window.scrollTo({ left: window.scrollX || 0, top: m.maxScroll * f, behavior: 'instant' });
        }
        reportDocumentScrollProgress();
        return f;
      }

      function copyCode(button, codeElement) {
        var codeText = codeElement ? (codeElement.textContent || '') : '';
        if (window.Android && window.Android.copyToClipboard) {
          window.Android.copyToClipboard(codeText);
          var oldLabel = button.textContent;
          button.textContent = 'Copied!';
          window.setTimeout(function () { button.textContent = oldLabel || 'Copy'; }, 1600);
        }
      }

      function decorateCodeBlocks() {
        var root = document.getElementById('document-content') || document.body;
        root.querySelectorAll('pre').forEach(function (pre) {
          if (pre.classList.contains('plain-text')) return;
          if (pre.parentElement && pre.parentElement.classList.contains('code-content')) return;
          var code = pre.querySelector('code') || pre;
          var language = 'Code';
          if (code.className) {
            var languageMatch = code.className.match(/language-([a-zA-Z0-9_-]+)/);
            if (languageMatch) language = languageMatch[1];
          }

          var container = document.createElement('div');
          container.className = 'code-block-container';
          var header = document.createElement('div');
          header.className = 'code-header';
          var languageLabel = document.createElement('span');
          languageLabel.className = 'code-lang';
          languageLabel.textContent = language;
          var copyButton = document.createElement('button');
          copyButton.className = 'copy-btn';
          copyButton.type = 'button';
          copyButton.textContent = 'Copy code';
          copyButton.onclick = function () { copyCode(copyButton, code); };
          header.appendChild(languageLabel);
          header.appendChild(copyButton);

          var content = document.createElement('div');
          content.className = 'code-content';
          var parent = pre.parentNode;
          if (!parent) return;
          parent.insertBefore(container, pre);
          container.appendChild(header);
          container.appendChild(content);
          content.appendChild(pre);
        });
      }

      function notifyContentRendered() {
        try {
          if (window.Android && window.Android.onContentRendered) {
            window.Android.onContentRendered();
          }
        } catch (e) { /* non-fatal */ }
      }

      document.addEventListener('DOMContentLoaded', function () {
        try { decorateCodeBlocks(); } catch (e) { /* non-fatal */ }
        try { installTextZoomTouchHandlers(); } catch (e) { /* non-fatal */ }
        var scroller = getTextScroller();
        if (scroller && !scroller.__scrollReportAttached) {
          scroller.__scrollReportAttached = true;
          scroller.addEventListener('scroll', scheduleScrollReport, { passive: true });
        }
        try { reportDocumentScrollProgress(); } catch (e) { /* non-fatal */ }
        if (window.requestAnimationFrame) {
          window.requestAnimationFrame(notifyContentRendered);
        } else {
          window.setTimeout(notifyContentRendered, 0);
        }
      });
      window.addEventListener('scroll', scheduleScrollReport, { passive: true });
      window.addEventListener('resize', function () {
        if (textZoomState.scale > 1.02) {
          var clamped = clampTextZoomTransform(textZoomState.tx, textZoomState.ty, textZoomState.scale);
          textZoomState.tx = clamped.tx;
          textZoomState.ty = clamped.ty;
          applyTextZoomTransform(false);
        }
        scheduleScrollReport();
      }, { passive: true });
    </script>
""".trimIndent()

/** Makes a safe HTML rendering of a TXT file while keeping fenced code copyable as separate blocks. */
internal fun buildPlainTextPreviewHtml(
    content: String,
    isDark: Boolean,
    fontSizePx: Int,
    themeBgHex: String? = null,
    themeFgHex: String? = null
): String {
    val background = themeBgHex ?: if (isDark) "#151514" else "#faf9f5"
    val foreground = themeFgHex ?: if (isDark) "#d1cfc7" else "#3d3d3a"
    val codeBackground = if (isDark) "#1f1e1b" else "#efe9de"
    val codeHeader = if (isDark) "#252320" else "#e8e0d2"
    val border = if (isDark) "#383530" else "#e6dfd8"
    val buttonColor = if (isDark) "#c7c2b8" else "#6c6a64"

    val body = FencedCodeParser.split(content).joinToString(separator = "") { segment ->
        when (segment) {
            is FencedCodeSegment.Plain -> "<pre class=\"plain-text\">${escapeHtml(segment.text)}</pre>"
            is FencedCodeSegment.Code -> {
                val safeLanguage = segment.language
                    .takeIf { it.isNotBlank() }
                    ?.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
                    ?.take(32)
                    .orEmpty()
                val languageClass = if (safeLanguage.isNotEmpty()) " language-$safeLanguage" else ""
                "<pre><code class=\"$languageClass\">${escapeHtml(segment.text)}</code></pre>"
            }
        }
    }

    return """
        <!doctype html>
        <html lang="en">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1.0, minimum-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <style>
            * { box-sizing: border-box; }
            html, body { width: 100%; height: 100%; min-height: 100vh; margin: 0; padding: 0; overflow: hidden; background: $background; color: $foreground; }
            body { font: ${fontSizePx}px/1.6 ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; overflow-wrap: anywhere; }
            #text-scroller { position: absolute; top: 0; right: 0; bottom: 0; left: 0; width: 100%; height: 100%; overflow-x: hidden; overflow-y: auto; overscroll-behavior: contain; -webkit-overflow-scrolling: touch; background: $background; padding: 0; }
            #text-stage { position: relative; width: 100%; min-height: 100%; }
            #zoom-layer { position: relative; width: 100%; min-height: 100%; transform-origin: 0 0; will-change: transform; touch-action: pan-y; }
            #document-content { width: 100%; max-width: 100%; padding: 16px; }
            pre { margin: 0; padding: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
            .plain-text { margin-bottom: 12px; }
            .code-block-container { margin: 0 0 16px; border: 1px solid $border; border-radius: 12px; overflow: hidden; background: $codeBackground; }
            .code-header { min-height: 40px; padding: 6px 12px; display: flex; align-items: center; justify-content: space-between; gap: 12px; background: $codeHeader; }
            .code-lang { color: $buttonColor; font-size: 11px; font-weight: 700; letter-spacing: .06em; text-transform: uppercase; }
            .copy-btn { padding: 6px 10px; border: 1px solid $border; border-radius: 8px; background: transparent; color: $buttonColor; font: 600 12px sans-serif; }
            .code-content { overflow-x: auto; padding: 14px; background: $codeBackground; }
            .code-content pre { white-space: pre; overflow-wrap: normal; }
            .search-highlight { background: rgba(37, 99, 235, 0.28); color: inherit; border-radius: 2px; }
            .search-highlight-active { background: #2563EB; color: #ffffff; outline: 2px solid rgba(96, 165, 250, 0.9); }
            .line-anchor-flash { background: rgba(37, 99, 235, 0.28); color: inherit; border-radius: 2px; outline: 2px solid #2563EB; transition: background 0.4s ease; }
            @media print {
              html, body { height: auto !important; min-height: 0 !important; overflow: visible !important; }
              #text-scroller { position: static !important; width: auto !important; height: auto !important; overflow: visible !important; }
              #text-stage { width: 100% !important; padding: 0 !important; display: block !important; }
              #zoom-layer { transform: none !important; transition: none !important; width: 100% !important; }
              #document-content { width: 100% !important; max-width: 100% !important; }
              .code-header, .copy-btn { display: none !important; }
              .code-block-container { break-inside: avoid; }
            }
          </style>
          $DocumentPreviewScript
        </head>
        <body><div id="text-scroller"><div id="text-stage"><div id="zoom-layer"><main id="document-content">$body</main></div></div></div></body>
        </html>
    """.trimIndent()
}

/** Escapes plain text before embedding it in generated HTML. */
internal fun escapeHtml(value: String): String = value
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")
    .replace("'", "&#39;")

/** Opens a read-only copy with an installed external viewer using a scoped content URI. */
internal fun openDocxExternally(context: Context, file: File) {
    if (!file.isFile || !file.canRead()) {
        android.widget.Toast.makeText(context, "DOCX file is unavailable or cannot be read", android.widget.Toast.LENGTH_LONG).show()
        return
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = android.content.ClipData.newUri(context.contentResolver, file.name, uri)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Open DOCX with"))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No compatible document viewer is installed", android.widget.Toast.LENGTH_LONG).show()
    }
}

/** Opens a PDF with an installed external viewer using a scoped content URI. */
internal fun openPdfInBrowser(context: Context, file: File) {
    if (!file.isFile || !file.canRead()) {
        android.widget.Toast.makeText(context, "PDF file is unavailable or cannot be read", android.widget.Toast.LENGTH_LONG).show()
        return
    }

    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        file
    )
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/pdf")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Open PDF with"))
    } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No PDF viewer is installed", android.widget.Toast.LENGTH_LONG).show()
    }
}

/**
 * Pure command-issuing policy for the WebView search pipelines (DOCX / TXT / MD).
 *
 * Loop 12 root cause for the reported "7 results but the arrows only reach 2-3":
 * both WebView search effects combined the query step and the navigation step into
 * ONE script. Every arrow press re-ran `searchWord()`, which rebuilds the highlight
 * list and resets the renderer's active index to 0, and the appended
 * `nextSearchMatch()` then only advanced one step from that freshly-reset index.
 * Deterministic outcome: the counter could never move past 2 on "next" no matter
 * how many matches existed (and "previous" always wrapped to the last match and
 * back). The list itself was never truncated — the commands were just wrong.
 *
 * The policy owns the *ordering* rules so the Compose effects stay thin:
 *  1. A query that has not been issued to the renderer yet is always searched first.
 *  2. Navigation triggers become next/prev DELTAS, never another `searchWord()`.
 *  3. A trigger counter that moved backwards (screen reset on file change) is
 *     absorbed silently instead of being re-issued as steps.
 */
object InViewerSearchCommandPolicy {

    /** Ledger of what the renderer has already been told to do. */
    data class Issued(
        val query: String? = null,
        val next: Int = 0,
        val prev: Int = 0
    )

    data class Plan(
        val search: Boolean,
        val nextSteps: Int,
        val prevSteps: Int,
        val issued: Issued
    ) {
        val isEmpty: Boolean get() = !search && nextSteps == 0 && prevSteps == 0
    }

    /**
     * Plans the next batch of renderer commands.
     *
     * @param issued last state actually delivered to the renderer.
     * @param query current find-bar query (raw, not normalized).
     * @param nextTarget monotonic "next" trigger counter owned by the screen.
     * @param prevTarget monotonic "previous" trigger counter owned by the screen.
     */
    fun plan(issued: Issued, query: String, nextTarget: Int, prevTarget: Int): Plan {
        val search = issued.query != query
        // Forward deltas only; a backwards move means the counters were reset
        // (file switched / find mode closed) and must be absorbed, not replayed.
        val nextSteps = (nextTarget - issued.next).coerceAtLeast(0)
        val prevSteps = (prevTarget - issued.prev).coerceAtLeast(0)
        return Plan(
            search = search,
            nextSteps = nextSteps,
            prevSteps = prevSteps,
            issued = Issued(query = query, next = nextTarget, prev = prevTarget)
        )
    }
}

/**
 * Pure match-navigation math shared by the viewer header find bar (Loop 10). Kept
 * side-effect free so the header arrows and the IME Search action provably walk the
 * same indices, and so the wrap-around behaviour is unit-testable without a device.
 */
object InViewerSearchNavigation {

    /**
     * Wraps forward through [count] matches. Returns null when there is nothing to
     * navigate (no matches), otherwise the next index clamped into [0, count).
     */
    fun nextIndex(current: Int, count: Int): Int? {
        if (count <= 0) return null
        val safeCurrent = if (current in 0 until count) current else 0
        return (safeCurrent + 1) % count
    }

    /**
     * Wraps backward through [count] matches. Returns null when there is nothing to
     * navigate (no matches), otherwise the previous index clamped into [0, count).
     */
    fun prevIndex(current: Int, count: Int): Int? {
        if (count <= 0) return null
        val safeCurrent = if (current in 0 until count) current else 0
        return (safeCurrent - 1 + count) % count
    }
}
