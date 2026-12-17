package com.example.core.format

import java.io.File
import java.io.RandomAccessFile

enum class PdfPrintDecision {
    ALLOW_DIRECT,
    REQUIRE_PASSWORD
}

/**
 * Gates PDF printing behind encryption detection and current-session unlock state.
 * Unencrypted PDFs print directly; encrypted PDFs unlocked in the active session
 * skip re-prompting unless modified on disk.
 */
object PdfPrintAuthPolicy {

    private const val SMALL_FILE_THRESHOLD_BYTES = 256L * 1024L
    private const val HEAD_SCAN_BYTES = 64 * 1024
    private const val TAIL_SCAN_BYTES = 128 * 1024
    private const val MAX_SESSION_ENTRIES = 256

    private val encryptTokenRegex = Regex("""/Encrypt(?:\s+\d+\s+\d+\s+R|\s*<<)""")
    private val unlockedSessionKeys = LinkedHashSet<String>()
    private val unlockedSessionPasswords = HashMap<String, String>()

    fun sessionKey(file: File): String {
        val canonical = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        return "$canonical|${file.length()}|${file.lastModified()}"
    }

    @Synchronized
    fun markUnlocked(file: File, password: String? = null) {
        if (!file.exists()) return
        val key = sessionKey(file)
        unlockedSessionKeys.remove(key)
        unlockedSessionKeys.add(key)
        if (password != null) {
            unlockedSessionPasswords[key] = password
        }
        while (unlockedSessionKeys.size > MAX_SESSION_ENTRIES) {
            val iterator = unlockedSessionKeys.iterator()
            if (iterator.hasNext()) {
                val evicted = iterator.next()
                iterator.remove()
                unlockedSessionPasswords.remove(evicted)
            } else {
                break
            }
        }
    }

    @Synchronized
    fun getSessionPassword(file: File): String? {
        if (!file.exists()) return null
        return unlockedSessionPasswords[sessionKey(file)]
    }

    @Synchronized
    fun isUnlockedInSession(file: File): Boolean {
        if (!file.exists()) return false
        return unlockedSessionKeys.contains(sessionKey(file))
    }

    @Synchronized
    fun clearSession() {
        unlockedSessionKeys.clear()
        unlockedSessionPasswords.clear()
    }

    fun resolvePrintDecision(file: File): PdfPrintDecision {
        if (!isPdfEncrypted(file)) return PdfPrintDecision.ALLOW_DIRECT
        return if (isUnlockedInSession(file)) {
            PdfPrintDecision.ALLOW_DIRECT
        } else {
            PdfPrintDecision.REQUIRE_PASSWORD
        }
    }

    fun isPdfEncrypted(file: File): Boolean {
        if (!file.isFile) return false
        val length = file.length()
        if (length <= 0L) return false
        return runCatching {
            if (length <= SMALL_FILE_THRESHOLD_BYTES) {
                containsEncryptDictionaryToken(file.readBytes())
            } else {
                RandomAccessFile(file, "r").use { raf ->
                    val headLen = minOf(HEAD_SCAN_BYTES.toLong(), length).toInt()
                    val headBuf = ByteArray(headLen)
                    raf.seek(0L)
                    raf.readFully(headBuf)
                    if (containsEncryptDictionaryToken(headBuf)) return@use true

                    val tailLen = minOf(TAIL_SCAN_BYTES.toLong(), length).toInt()
                    val tailOffset = (length - tailLen).coerceAtLeast(0L)
                    val tailBuf = ByteArray(tailLen)
                    raf.seek(tailOffset)
                    raf.readFully(tailBuf)
                    containsEncryptDictionaryToken(tailBuf)
                }
            }
        }.getOrDefault(false)
    }

    internal fun containsEncryptDictionaryToken(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val text = String(bytes, Charsets.ISO_8859_1)
        return encryptTokenRegex.containsMatchIn(text)
    }
}
