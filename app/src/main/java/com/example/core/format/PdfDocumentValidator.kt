package com.example.core.format

import java.io.File
import java.io.FileInputStream

/**
 * Fast pre-flight validator for local PDF files before allocating a PDF.js WebView session.
 * Accepts PDFs with up to 1024 bytes of junk header prefix before `%PDF-` (matching
 * [FormatDetector]) while failing immediately on missing, unreadable, zero-byte, or non-PDF files.
 */
object PdfDocumentValidator {

    data class ValidationResult(
        val isValid: Boolean,
        val errorMessage: String? = null
    )

    private val PDF_MAGIC = "%PDF-".toByteArray(Charsets.US_ASCII)
    private const val HEADER_SCAN_LIMIT = 1024

    fun validate(file: File): ValidationResult {
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return ValidationResult(isValid = false, errorMessage = "This PDF file could not be read.")
        }
        val length = file.length()
        if (length <= 0L) {
            return ValidationResult(isValid = false, errorMessage = "This PDF file is empty.")
        }
        val buffer = ByteArray(minOf(length, HEADER_SCAN_LIMIT.toLong()).toInt())
        val bytesRead = runCatching {
            FileInputStream(file).use { input ->
                var offset = 0
                while (offset < buffer.size) {
                    val count = input.read(buffer, offset, buffer.size - offset)
                    if (count <= 0) break
                    offset += count
                }
                offset
            }
        }.getOrElse {
            return ValidationResult(isValid = false, errorMessage = "This PDF file could not be read.")
        }

        if (bytesRead < PDF_MAGIC.size || !containsMagic(buffer, bytesRead)) {
            return ValidationResult(
                isValid = false,
                errorMessage = "The file appears damaged or is not a valid PDF document."
            )
        }
        return ValidationResult(isValid = true)
    }

    private fun containsMagic(bytes: ByteArray, length: Int): Boolean {
        val lastStart = length - PDF_MAGIC.size
        for (i in 0..lastStart) {
            var matched = true
            for (j in PDF_MAGIC.indices) {
                if (bytes[i + j] != PDF_MAGIC[j]) {
                    matched = false
                    break
                }
            }
            if (matched) return true
        }
        return false
    }
}
