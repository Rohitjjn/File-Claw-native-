package com.example.utils

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfRangeResponderSliceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `openSliceStream returns exact byte slices across multi-chunk document`() {
        val file = tempFolder.newFile("multipage.pdf")
        val totalSize = 300_000
        val payload = ByteArray(totalSize) { index -> ((index * 31 + 7) and 0xFF).toByte() }
        file.writeBytes(payload)

        // Header slice (first 64 KiB)
        val headerSlice = PdfRangeResponder.openSliceStream(file, 0L, 65_535L)
        assertNotNull(headerSlice)
        assertEquals(65_536L, headerSlice!!.second)
        val headerBytes = headerSlice.first.use { it.readBytes() }
        assertArrayEquals(payload.copyOfRange(0, 65_536), headerBytes)

        // Tail / xref slice clamped past EOF
        val tailStart = 262_144L
        val tailSlice = PdfRangeResponder.openSliceStream(file, tailStart, 500_000L)
        assertNotNull(tailSlice)
        assertEquals(totalSize - tailStart, tailSlice!!.second)
        val tailBytes = tailSlice.first.use { it.readBytes() }
        assertArrayEquals(payload.copyOfRange(tailStart.toInt(), totalSize), tailBytes)
    }

    @Test
    fun `openSliceStream rejects invalid or missing file slices`() {
        val missing = File(tempFolder.root, "missing.pdf")
        assertNull(PdfRangeResponder.openSliceStream(missing, 0L, 100L))

        val empty = tempFolder.newFile("empty.pdf")
        assertNull(PdfRangeResponder.openSliceStream(empty, 0L, 100L))

        val file = tempFolder.newFile("small.pdf")
        file.writeBytes(ByteArray(100) { 1 })
        assertNull(PdfRangeResponder.openSliceStream(file, -1L, 10L))
        assertNull(PdfRangeResponder.openSliceStream(file, 100L, 120L))
        assertNull(PdfRangeResponder.openSliceStream(file, 50L, 40L))
    }
}
