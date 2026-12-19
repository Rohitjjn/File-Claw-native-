package com.example.ui.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentPreviewSupportTest {
    @Test
    fun plainTextPreviewKeepsFencedCodeCopyableAndEscapesMarkup() {
        val html = buildPlainTextPreviewHtml(
            "before\n```kotlin\nprintln(\"<safe>\")\n```\nafter",
            isDark = false,
            fontSizePx = 15
        )

        assertTrue(html.contains("<pre class=\"plain-text\">before\n</pre>"))
        assertTrue(html.contains("<pre><code class=\" language-kotlin\">"))
        assertTrue(html.contains("println(&quot;&lt;safe&gt;&quot;)"))
        assertTrue(html.contains("Copy code"))
        assertTrue(html.contains("id=\"document-content\""))
        assertFalse(html.contains("</safe>"))
    }

    @Test
    fun plainTextPreviewDoesNotCreateCodeCopyButtonForUnfencedText() {
        val html = buildPlainTextPreviewHtml("ordinary text\nno fenced blocks", isDark = true, fontSizePx = 15)

        assertTrue(html.contains("<pre class=\"plain-text\">ordinary text\nno fenced blocks</pre>"))
        assertFalse(html.contains("<pre><code"))
    }

    @Test
    fun plainTextPreviewUsesExplicitBoundsAndReadinessCallback() {
        val html = buildPlainTextPreviewHtml("Hello\nWorld", isDark = false, fontSizePx = 16)

        assertTrue(html.contains("top: 0; right: 0; bottom: 0; left: 0;"))
        assertFalse(html.contains("inset: 0"))
        assertTrue(html.contains("onContentRendered"))
        assertTrue(html.contains("min-height: 100vh"))
        assertTrue(html.contains("@media print"))
    }

    @Test
    fun searchableDocumentWebViewUsesOfflineAssetLoaderAndExplicitLayout() {
        val candidates = listOf(
            java.io.File("src/main/java/com/example/ui/preview/viewers/TextDocumentPreviews.kt"),
            java.io.File("app/src/main/java/com/example/ui/preview/viewers/TextDocumentPreviews.kt")
        )
        val source = candidates.first { it.isFile }.readText()

        assertTrue(source.contains("WebViewAssetLoader.Builder()"))
        assertTrue(source.contains("TXT_PREVIEW_PATH_PREFIX"))
        assertTrue(source.contains("ViewGroup.LayoutParams.MATCH_PARENT"))
        assertTrue(source.contains("useWideViewPort = false"))
        assertTrue(source.contains("loadWithOverviewMode = false"))
        assertTrue(source.contains("Log.d(\"TXT_PREVIEW\""))
        assertFalse(source.contains("loadDataWithBaseURL(null"))
        assertFalse(source.contains("inset: 0"))
    }
}

