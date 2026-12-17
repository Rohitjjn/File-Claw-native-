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
        target.scrollIntoView({ behavior: 'smooth', block: 'start' });
        flashElement(target);
        return true;
      }

      // Scrolls to a source line by walking text nodes and counting newlines.
      // Exact for plain text (pre blocks keep real newlines); approximate for
      // rendered markdown whose block layout collapses blank lines.
      function scrollToLine(targetLine) {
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

      // ---- Pre-initialized zoom anchor space & focal zoom -------------------------
      var textZoomAnchorInitialized = false;
      var textZoomBaseScrollLeft = 0;
      var textZoomPadTop = 0;
      var textZoomPadBottom = 0;

      function getTextScroller() {
        return document.getElementById('text-scroller');
      }

      function contentTextScrollBounds(scroller) {
        if (!scroller) return { minTop: 0, maxTop: 0 };
        var minTop = textZoomAnchorInitialized ? textZoomPadTop : 0;
        var maxRaw = Math.max(0, scroller.scrollHeight - scroller.clientHeight);
        var maxTop = textZoomAnchorInitialized ? Math.max(minTop, maxRaw - textZoomPadBottom) : maxRaw;
        return { minTop: minTop, maxTop: maxTop };
      }

      function clampUnzoomedTextScrollerBounds(scroller) {
        var s = scroller || getTextScroller();
        if (!s || !textZoomAnchorInitialized || window.__textZoomSettling) return;
        var v = window.visualViewport;
        var scale = (v && v.scale > 0) ? v.scale : 1;
        if (scale > 1.05) return;
        if (Math.abs(s.scrollLeft - textZoomBaseScrollLeft) > 0.5) {
          s.scrollLeft = textZoomBaseScrollLeft;
        }
        var bounds = contentTextScrollBounds(s);
        if (s.scrollTop < bounds.minTop) {
          s.scrollTop = bounds.minTop;
        } else if (s.scrollTop > bounds.maxTop) {
          s.scrollTop = bounds.maxTop;
        }
      }

      function refreshTextZoomAnchorMetrics(scroller, doc) {
        var s = scroller || getTextScroller();
        var d = doc || document.getElementById('document-content');
        var stage = document.getElementById('text-stage');
        var stageStyle = stage ? getComputedStyle(stage) : null;
        textZoomPadTop = stageStyle ? (parseFloat(stageStyle.paddingTop) || 0) : 0;
        textZoomPadBottom = stageStyle ? (parseFloat(stageStyle.paddingBottom) || 0) : 0;
        if (s && d) {
          var docRect = d.getBoundingClientRect();
          var scrollerRect = s.getBoundingClientRect();
          textZoomBaseScrollLeft = Math.max(0, s.scrollLeft + (docRect.left - scrollerRect.left));
        } else if (s) {
          textZoomBaseScrollLeft = Math.max(0, (s.clientWidth || 0) * 0.5);
        }
        var v = window.visualViewport;
        var scale = (v && v.scale > 0) ? v.scale : 1;
        window.__textInitialZoomMetrics = {
          initialized: true,
          scale: scale,
          baseScrollLeft: textZoomBaseScrollLeft,
          padTop: textZoomPadTop,
          padBottom: textZoomPadBottom,
          scrollTop: s ? s.scrollTop : (window.scrollY || 0)
        };
        return window.__textInitialZoomMetrics;
      }

      function initTextZoomAnchorSpace() {
        var scroller = getTextScroller();
        var doc = document.getElementById('document-content');
        if (!scroller || !doc) return { initialized: false };
        if (!textZoomAnchorInitialized || !scroller.classList.contains('zoom-anchor-space')) {
          var before = doc.getBoundingClientRect();
          scroller.classList.add('zoom-anchor-space');
          void scroller.offsetWidth;
          var after = doc.getBoundingClientRect();
          scroller.scrollLeft = Math.max(0, scroller.scrollLeft + (after.left - before.left));
          scroller.scrollTop = Math.max(0, scroller.scrollTop + (after.top - before.top));
          textZoomAnchorInitialized = true;
        }
        var metrics = refreshTextZoomAnchorMetrics(scroller, doc);
        clampUnzoomedTextScrollerBounds(scroller);
        return metrics;
      }

      function applyTextFocalZoom(anchorX, anchorY, tapX, tapY, density, targetScale) {
        window.__textZoomSettling = true;
        var scroller = getTextScroller();
        var doc = document.getElementById('document-content');
        var v = window.visualViewport;
        if (!v) {
          window.__textZoomSettling = false;
          return;
        }
        if (!scroller || !doc) {
          var stableWin = 0;
          var triesWin = 0;
          var correctedWin = false;
          function settleWin() {
            var scale = v.scale > 0 ? v.scale : 1;
            if (Math.abs(scale - targetScale) > Math.max(0.05, targetScale * 0.03) && triesWin < 20) {
              triesWin++;
              requestAnimationFrame(settleWin);
              return;
            }
            if (!correctedWin) {
              correctedWin = true;
              var curX = v.pageLeft + tapX / (density * scale);
              var curY = v.pageTop + tapY / (density * scale);
              window.scrollBy({ left: anchorX - curX, top: anchorY - curY, behavior: 'instant' });
            } else {
              stableWin++;
            }
            if (stableWin < 3 && triesWin++ < 24) {
              requestAnimationFrame(settleWin);
              return;
            }
            window.__textZoomSettling = false;
          }
          requestAnimationFrame(settleWin);
          return;
        }
        if (!textZoomAnchorInitialized) {
          initTextZoomAnchorSpace();
        }
        var stable = 0;
        var tries = 0;
        var correctedOnce = false;
        var staleRereadOnce = false;
        function readFocalDelta() {
          var r = doc.getBoundingClientRect();
          var sr = scroller.getBoundingClientRect();
          var scale = v.scale > 0 ? v.scale : 1;
          var x = tapX / (density * scale) + v.offsetLeft - (r.left - sr.left);
          var y = tapY / (density * scale) + v.offsetTop - (r.top - sr.top);
          return { scale: scale, dx: anchorX - x, dy: anchorY - y };
        }
        function applyClampedScroll(dx, dy) {
          var maxLeft = Math.max(0, scroller.scrollWidth - scroller.clientWidth);
          var maxTop = Math.max(0, scroller.scrollHeight - scroller.clientHeight);
          scroller.scrollLeft = Math.max(0, Math.min(maxLeft, scroller.scrollLeft + dx));
          scroller.scrollTop = Math.max(0, Math.min(maxTop, scroller.scrollTop + dy));
        }
        function settle() {
          var m = readFocalDelta();
          if (Math.abs(m.scale - targetScale) > Math.max(0.05, targetScale * 0.03)) {
            stable = 0;
            if (tries++ < 24) {
              requestAnimationFrame(settle);
            } else {
              window.__textZoomSettling = false;
            }
            return;
          }
          var viewportH = Math.max(1, scroller.clientHeight || window.innerHeight || 1);
          if (!correctedOnce) {
            if (!staleRereadOnce && Math.abs(m.dy) > viewportH * 0.40) {
              staleRereadOnce = true;
              void scroller.offsetHeight;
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
          window.__textZoomSettling = false;
          reportDocumentScrollProgress();
        }
        requestAnimationFrame(settle);
      }

      function prepareTextZoomOut(anchorX, anchorY, tapX, tapY, density, targetScale) {
        var v = window.visualViewport;
        var scale = (v && v.scale > 0) ? v.scale : 1;
        if (Math.abs(scale - targetScale) > Math.max(0.05, targetScale * 0.05)) {
          return { ready: false };
        }
        var scroller = getTextScroller();
        var doc = document.getElementById('document-content');
        if (!scroller || !doc || !v) {
          var desiredTop = Math.max(0, anchorY - tapY / (density * scale));
          window.scrollTo({ left: 0, top: desiredTop, behavior: 'instant' });
          var pL = v ? v.pageLeft : (window.scrollX || 0);
          var pT = v ? v.pageTop : (window.scrollY || 0);
          return { ready: true, sx1: (anchorX - pL) * (density * scale), sy1: (anchorY - pT) * (density * scale) };
        }
        if (!textZoomAnchorInitialized) {
          initTextZoomAnchorSpace();
        }
        var bounds = contentTextScrollBounds(scroller);
        scroller.scrollLeft = textZoomBaseScrollLeft;
        var r = doc.getBoundingClientRect();
        var sr = scroller.getBoundingClientRect();
        var curY = tapY / (density * scale) + v.offsetTop - (r.top - sr.top);
        scroller.scrollTop = Math.max(bounds.minTop, Math.min(bounds.maxTop, scroller.scrollTop + (anchorY - curY)));
        var r1 = doc.getBoundingClientRect();
        var sr1 = scroller.getBoundingClientRect();
        reportDocumentScrollProgress();
        return {
          ready: true,
          sx1: ((r1.left - sr1.left) + anchorX - v.offsetLeft) * (density * scale),
          sy1: ((r1.top - sr1.top) + anchorY - v.offsetTop) * (density * scale)
        };
      }

      // ---- Browser-style viewer zoom (25% - 500%) ----------------------------------
      function setViewerZoom(percent) {
        var p = parseInt(percent, 10);
        if (isNaN(p)) p = 100;
        p = Math.max(25, Math.min(500, p));
        document.body.style.zoom = (p / 100);
        if (textZoomAnchorInitialized) {
          refreshTextZoomAnchorMetrics();
          clampUnzoomedTextScrollerBounds();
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
          var bounds = contentTextScrollBounds(scroller);
          var viewH = Math.max(1, scroller.clientHeight || window.innerHeight || 1);
          var docEl = document.getElementById('document-content');
          var docH = Math.max(docEl ? docEl.scrollHeight : 0, bounds.maxTop - bounds.minTop + viewH);
          var maxScroll = Math.max(0, bounds.maxTop - bounds.minTop);
          var fraction = maxScroll > 0
            ? Math.max(0, Math.min(1, (scroller.scrollTop - bounds.minTop) / maxScroll))
            : 0;
          var totalPages = Math.max(1, Math.ceil(docH / viewH));
          var currentPage = Math.max(1, Math.min(totalPages, Math.floor(fraction * (totalPages - 1) + 1.0001)));
          return { fraction: fraction, currentPage: currentPage, totalPages: totalPages, maxScroll: maxScroll, minTop: bounds.minTop };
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
        var f = Math.max(0, Math.min(1, Number(fraction) || 0));
        var m = getScrollMetrics();
        var scroller = getTextScroller();
        if (scroller) {
          scroller.scrollTop = (m.minTop || 0) + (m.maxScroll * f);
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

      document.addEventListener('DOMContentLoaded', function () {
        decorateCodeBlocks();
        initTextZoomAnchorSpace();
        var scroller = getTextScroller();
        if (scroller) {
          scroller.addEventListener('scroll', function () {
            clampUnzoomedTextScrollerBounds(scroller);
            scheduleScrollReport();
          }, { passive: true });
        }
        reportDocumentScrollProgress();
      });
      window.addEventListener('scroll', scheduleScrollReport, { passive: true });
      window.addEventListener('resize', function () {
        if (textZoomAnchorInitialized) {
          refreshTextZoomAnchorMetrics();
          clampUnzoomedTextScrollerBounds();
        }
        scheduleScrollReport();
      }, { passive: true });
      if (window.visualViewport) {
        window.visualViewport.addEventListener('resize', function () {
          clampUnzoomedTextScrollerBounds();
        }, { passive: true });
      }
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
          <meta name="viewport" content="width=device-width, initial-scale=1, minimum-scale=0.25, maximum-scale=5, user-scalable=yes">
          <style>
            * { box-sizing: border-box; }
            html, body { width: 100%; height: 100%; margin: 0; overflow: hidden; background: $background; color: $foreground; }
            body { font: ${fontSizePx}px/1.6 ui-monospace, SFMono-Regular, Menlo, Consolas, monospace; overflow-wrap: anywhere; }
            #text-scroller { position: absolute; inset: 0; overflow: auto; overscroll-behavior: contain; -webkit-overflow-scrolling: touch; background: $background; }
            #text-stage { position: relative; display: flex; justify-content: center; align-items: flex-start; width: 100%; min-height: 100%; }
            #document-content { flex: 0 0 100%; width: 100%; max-width: 100%; padding: 16px; }
            #text-scroller.zoom-anchor-space #text-stage { width: 200%; justify-content: flex-start; padding-top: 50vh; padding-bottom: 50vh; }
            #text-scroller.zoom-anchor-space #text-stage::before { content: ""; flex: 0 0 25%; }
            #text-scroller.zoom-anchor-space #document-content { flex: 0 0 50%; width: 50%; max-width: none; }
            pre { margin: 0; padding: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
            .plain-text { margin-bottom: 12px; }
            .code-block-container { margin: 0 0 16px; border: 1px solid $border; border-radius: 12px; overflow: hidden; background: $codeBackground; }
            .code-header { min-height: 40px; padding: 6px 12px; display: flex; align-items: center; justify-content: space-between; gap: 12px; background: $codeHeader; }
            .code-lang { color: $buttonColor; font-size: 11px; font-weight: 700; letter-spacing: .06em; text-transform: uppercase; }
            .copy-btn { padding: 6px 10px; border: 1px solid $border; border-radius: 8px; background: transparent; color: $buttonColor; font: 600 12px sans-serif; }
            .code-content { overflow-x: auto; padding: 14px; background: $codeBackground; }
            .code-content pre { white-space: pre; overflow-wrap: normal; }
            .search-highlight { background: rgba(204, 120, 92, 0.32); color: inherit; border-radius: 2px; }
            .search-highlight-active { background: #cc785c; color: #ffffff; outline: 2px solid rgba(232, 165, 90, 0.9); }
            .line-anchor-flash { background: rgba(204, 120, 92, 0.32); color: inherit; border-radius: 2px; outline: 2px solid #cc785c; transition: background 0.4s ease; }
            @media print {
              html, body { height: auto !important; overflow: visible !important; }
              #text-scroller { position: static !important; overflow: visible !important; }
              #text-stage { width: 100% !important; padding: 0 !important; display: block !important; }
              #text-stage::before { display: none !important; }
              #document-content { flex: none !important; width: 100% !important; max-width: 100% !important; }
              .code-header, .copy-btn { display: none !important; }
              .code-block-container { break-inside: avoid; }
            }
          </style>
          $DocumentPreviewScript
        </head>
        <body><div id="text-scroller"><div id="text-stage"><main id="document-content">$body</main></div></div></body>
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
