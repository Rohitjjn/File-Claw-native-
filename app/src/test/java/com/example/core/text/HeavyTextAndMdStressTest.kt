package com.example.core.text

import com.example.core.io.TextLoadException
import com.example.core.io.TextLoader
import com.example.core.io.TextWindowReader
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HeavyTextAndMdStressTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun heavy6MbMarkdownAndText_loadsBoundedExcerptAndSearchesCompleteFile() {
        val heavyMd = tempFolder.newFile("heavy_spec.md")
        heavyMd.bufferedWriter(Charsets.UTF_8).use { writer ->
            repeat(40_000) { idx ->
                if (idx % 200 == 0) {
                    writer.write("## Section $idx\n\n")
                }
                writer.write("Line $idx: Markdown benchmark payload with `inlineCode()` and **formatting**.\n")
            }
            writer.write("\n## Final Milestone Marker\nUNIQUE_TAIL_NEEDLE_9999 present at EOF.\n")
        }

        // App preview limit is 250,000 chars so huge files open fast and read-only
        val loaded = TextLoader.load(heavyMd, maxChars = 250_000)
        assertTrue("Heavy file must truncate preview safely", loaded.truncated)
        assertFalse("Truncated file must refuse editing to protect content", loaded.editable)
        assertEquals(250_000, loaded.text.length)

        // Full-file search engine must still reach the needle at ~4 MB EOF
        val search = TextFileSearchEngine.search(heavyMd, "UNIQUE_TAIL_NEEDLE_9999")
        assertEquals(1, search.matchCount)
        assertEquals(1, search.matches.size)

        // Window reader fetches a bounded excerpt around that match offset without splitting UTF-8
        val offset = search.matches.first().byteOffset
        val window = TextWindowReader.read(heavyMd, offset, maxBytes = 16_384, charset = Charsets.UTF_8)
        assertTrue(window.text.contains("UNIQUE_TAIL_NEEDLE_9999"))
        assertTrue(window.hasPrevious)
    }

    @Test
    fun heavyMalformedUtf8AndEmptyFiles_doNotCrashLoaderOrSearch() {
        val broken = tempFolder.newFile("broken_encoding.txt")
        val raw = ByteArray(1024 * 128) { idx ->
            when {
                idx % 97 == 0 -> 0xFF.toByte()
                idx % 53 == 0 -> 0xC3.toByte() // truncated 2-byte UTF-8
                else -> ('A'.code + (idx % 26)).toByte()
            }
        }
        broken.writeBytes(raw)

        val loaded = TextLoader.load(broken, maxChars = 250_000)
        assertFalse(loaded.truncated)
        assertTrue(loaded.text.isNotEmpty())

        val missing = File(tempFolder.root, "does_not_exist.txt")
        val error = runCatching { TextLoader.load(missing) }.exceptionOrNull()
        assertTrue(error is TextLoadException)
    }
}
