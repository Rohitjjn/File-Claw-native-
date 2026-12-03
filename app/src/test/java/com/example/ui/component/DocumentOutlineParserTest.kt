package com.example.ui.component

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentOutlineParserTest {

    @Test
    fun parseHeadings_ignoresHashesInsideFencedCodeBlocks() {
        val markdown = """
            # Overview
            Some text
            ```bash
            # Not a heading
            ## Also a shell comment
            ```
            ~~~python
            # Python comment
            ~~~
            ## Architecture ###
        """.trimIndent()

        val headings = DocumentOutlineParser.parseHeadings(markdown)

        assertEquals(2, headings.size)
        assertEquals(HeadingItem(level = 1, title = "Overview", lineNumber = 1), headings[0])
        assertEquals(HeadingItem(level = 2, title = "Architecture", lineNumber = 10), headings[1])
    }

    @Test
    fun parseHeadings_supportsSetextAndSkipsEmptyHeadings() {
        val markdown = """
            Title One
            =========

            ###   

            Section Two
            -----------
        """.trimIndent()

        val headings = DocumentOutlineParser.parseHeadings(markdown)

        assertEquals(2, headings.size)
        assertEquals(HeadingItem(level = 1, title = "Title One", lineNumber = 1), headings[0])
        assertEquals(HeadingItem(level = 2, title = "Section Two", lineNumber = 6), headings[1])
    }
}
