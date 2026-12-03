package com.example.ui.preview.pdf

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfReaderUriPolicyTest {
    @Test
    fun allowsBundledReaderAndLocalDocumentRoutesOnly() {
        assertTrue(
            isBundledPdfReaderUriParts(
                scheme = "https",
                host = "appassets.androidplatform.net",
                port = -1,
                userInfo = null,
                path = "/assets/pdfjs/search.html"
            )
        )
        assertTrue(
            isBundledPdfReaderUriParts(
                scheme = "https",
                host = "appassets.androidplatform.net",
                port = 443,
                userInfo = null,
                path = "/search-pdf/document.pdf"
            )
        )
    }

    @Test
    fun blocksExternalOrNonStandardReaderUris() {
        assertFalse(
            isBundledPdfReaderUriParts(
                scheme = "https",
                host = "example.com",
                port = -1,
                userInfo = null,
                path = "/assets/pdfjs/search.html"
            )
        )
        assertFalse(
            isBundledPdfReaderUriParts(
                scheme = "http",
                host = "appassets.androidplatform.net",
                port = -1,
                userInfo = null,
                path = "/assets/pdfjs/search.html"
            )
        )
        assertFalse(
            isBundledPdfReaderUriParts(
                scheme = "https",
                host = "appassets.androidplatform.net",
                port = -1,
                userInfo = "user",
                path = "/assets/pdfjs/search.html"
            )
        )
        assertFalse(
            isBundledPdfReaderUriParts(
                scheme = "https",
                host = "appassets.androidplatform.net",
                port = 8443,
                userInfo = null,
                path = "/assets/pdfjs/search.html"
            )
        )
        assertFalse(
            isBundledPdfReaderUriParts(
                scheme = "https",
                host = "appassets.androidplatform.net",
                port = -1,
                userInfo = null,
                path = "/assets/docx_viewer/index.html"
            )
        )
    }

    @Test
    fun parsesValidSliceQueriesAndRejectsInvalidBounds() {
        org.junit.Assert.assertEquals(0L to 65535L, parsePdfSliceQuery("0", "65535"))
        org.junit.Assert.assertEquals(131072L to 131072L, parsePdfSliceQuery("131072", "131072"))
        org.junit.Assert.assertNull(parsePdfSliceQuery(null, "100"))
        org.junit.Assert.assertNull(parsePdfSliceQuery("0", null))
        org.junit.Assert.assertNull(parsePdfSliceQuery("-1", "100"))
        org.junit.Assert.assertNull(parsePdfSliceQuery("200", "100"))
        org.junit.Assert.assertNull(parsePdfSliceQuery("abc", "100"))
    }
}
