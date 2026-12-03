package com.example.ui.preview.pdf

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTrayActionTest {
    @Test
    fun readingTrayPreservesFivePdfActionsInOrder() {
        assertEquals(
            listOf("Page", "Rotate", "Search", "Print", "Share"),
            PdfTrayAction.entries.map { it.label }
        )
    }
}
