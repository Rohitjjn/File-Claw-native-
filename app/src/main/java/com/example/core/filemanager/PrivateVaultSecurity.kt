package com.example.core.filemanager

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.example.core.security.PathGuard
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class VaultEntry(
    val id: String,
    val vaultFile: File,
    val displayName: String,
    val originalPath: String,
    val originalSize: Long,
    val originalModified: Long,
    val isDirectory: Boolean,
    val encryptedAt: Long
) {
    val extension: String
        get() = if (isDirectory) "" else displayName.substringAfterLast('.', "").lowercase()
}

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class Mismatch(val remainingAttempts: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Int) : PinVerifyResult
}

enum class PinStrength {
    STRONG,
    WEAK_REPEATED,
    WEAK_SEQUENTIAL
}

/**
 * PBKDF2-HMAC-SHA256 PIN manager with random 16-byte salt, constant-time equality check,
 * and automatic failed-attempt cooldown.
 */
class VaultAuthManager(
    context: Context,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isPinSet(): Boolean {
        val hash = prefs.getString(KEY_PIN_HASH, null)
        val salt = prefs.getString(KEY_PIN_SALT, null)
        return !hash.isNullOrBlank() && !salt.isNullOrBlank()
    }

    fun isValidPinFormat(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { it.isDigit() }

    fun checkPinStrength(pin: String): PinStrength {
        if (!isValidPinFormat(pin)) return PinStrength.WEAK_REPEATED
        if (pin.all { it == pin[0] }) return PinStrength.WEAK_REPEATED
        val digits = pin.map { it - '0' }
        val isAscending = (0 until digits.lastIndex).all { i -> digits[i + 1] - digits[i] == 1 }
        val isDescending = (0 until digits.lastIndex).all { i -> digits[i] - digits[i + 1] == 1 }
        return if (isAscending || isDescending) PinStrength.WEAK_SEQUENTIAL else PinStrength.STRONG
    }

    fun isBiometricEnabled(): Boolean = prefs.getBoolean(KEY_BIOMETRIC_ENABLED, true)

    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply()
    }

    fun setupPin(pin: String): Boolean {
        if (!isValidPinFormat(pin)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derivePinHash(pin, salt)
        prefs.edit()
            .putString(KEY_PIN_SALT, Base64.getEncoder().encodeToString(salt))
            .putString(KEY_PIN_HASH, Base64.getEncoder().encodeToString(hash))
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
            .apply()
        return true
    }

    fun verifyPin(pin: String): PinVerifyResult {
        val now = clockMs()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (lockoutUntil > now) {
            val secs = (((lockoutUntil - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PinVerifyResult.LockedOut(secs)
        }

        val saltB64 = prefs.getString(KEY_PIN_SALT, null)
        val hashB64 = prefs.getString(KEY_PIN_HASH, null)
        if (saltB64.isNullOrBlank() || hashB64.isNullOrBlank()) {
            return PinVerifyResult.Success
        }

        val salt = Base64.getDecoder().decode(saltB64)
        val expectedHash = Base64.getDecoder().decode(hashB64)
        val candidateHash = derivePinHash(pin, salt)

        return if (MessageDigest.isEqual(expectedHash, candidateHash)) {
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                .apply()
            PinVerifyResult.Success
        } else {
            val fails = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
            if (fails >= MAX_ATTEMPTS) {
                val until = now + LOCKOUT_DURATION_MS
                prefs.edit()
                    .putInt(KEY_FAILED_ATTEMPTS, 0)
                    .putLong(KEY_LOCKOUT_UNTIL_MS, until)
                    .apply()
                PinVerifyResult.LockedOut((LOCKOUT_DURATION_MS / 1000L).toInt())
            } else {
                prefs.edit().putInt(KEY_FAILED_ATTEMPTS, fails).apply()
                PinVerifyResult.Mismatch(MAX_ATTEMPTS - fails)
            }
        }
    }

    fun remainingLockoutSeconds(): Int {
        val now = clockMs()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (lockoutUntil <= now) return 0
        return (((lockoutUntil - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
    }

    fun changePin(currentPin: String, newPin: String): PinVerifyResult {
        if (!isValidPinFormat(newPin)) {
            return PinVerifyResult.Mismatch(MAX_ATTEMPTS)
        }
        val check = verifyPin(currentPin)
        if (check is PinVerifyResult.Success) {
            setupPin(newPin)
        }
        return check
    }

    fun clearPin(currentPin: String): PinVerifyResult {
        val check = verifyPin(currentPin)
        if (check is PinVerifyResult.Success) {
            prefs.edit()
                .remove(KEY_PIN_HASH)
                .remove(KEY_PIN_SALT)
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                .apply()
        }
        return check
    }

    fun hasSecurityQuestion(): Boolean {
        val q = prefs.getString(KEY_SEC_QUESTION, null)
        val salt = prefs.getString(KEY_SEC_ANSWER_SALT, null)
        val hash = prefs.getString(KEY_SEC_ANSWER_HASH, null)
        return !q.isNullOrBlank() && !salt.isNullOrBlank() && !hash.isNullOrBlank()
    }

    fun getSecurityQuestion(): String? =
        prefs.getString(KEY_SEC_QUESTION, null)?.takeIf { it.isNotBlank() }

    fun setSecurityQuestion(questionId: Int, customQuestion: String?, answer: String): Boolean {
        val resolvedQuestion = if (!customQuestion.isNullOrBlank()) {
            customQuestion.trim()
        } else {
            PRESET_SECURITY_QUESTIONS.getOrNull(questionId)?.trim().orEmpty()
        }
        if (resolvedQuestion.length < MIN_QUESTION_LENGTH) return false

        val normalized = normalizeSecurityAnswer(answer)
        if (normalized.length < MIN_SECURITY_ANSWER_LENGTH) return false

        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hashSecurityAnswer(normalized, salt)
        prefs.edit()
            .putString(KEY_SEC_QUESTION, resolvedQuestion)
            .putString(KEY_SEC_ANSWER_SALT, Base64.getEncoder().encodeToString(salt))
            .putString(KEY_SEC_ANSWER_HASH, Base64.getEncoder().encodeToString(hash))
            .apply()
        return true
    }

    fun verifySecurityAnswer(answer: String): Boolean {
        if (remainingLockoutSeconds() > 0) return false
        val saltB64 = prefs.getString(KEY_SEC_ANSWER_SALT, null) ?: return false
        val hashB64 = prefs.getString(KEY_SEC_ANSWER_HASH, null) ?: return false
        val normalized = normalizeSecurityAnswer(answer)
        if (normalized.length < MIN_SECURITY_ANSWER_LENGTH) return false
        val salt = runCatching { Base64.getDecoder().decode(saltB64) }.getOrNull() ?: return false
        val expectedHash = runCatching { Base64.getDecoder().decode(hashB64) }.getOrNull() ?: return false
        val candidateHash = hashSecurityAnswer(normalized, salt)
        return MessageDigest.isEqual(expectedHash, candidateHash)
    }

    fun verifySecurityAnswerAttempt(answer: String): PinVerifyResult {
        val now = clockMs()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (lockoutUntil > now) {
            val secs = (((lockoutUntil - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PinVerifyResult.LockedOut(secs)
        }
        if (!hasSecurityQuestion()) {
            return PinVerifyResult.Mismatch(MAX_ATTEMPTS)
        }
        return if (verifySecurityAnswer(answer)) {
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, 0L)
                .apply()
            PinVerifyResult.Success
        } else {
            recordSecurityAnswerFailure(now)
        }
    }

    fun resetPinWithSecurityAnswer(answer: String, newPin: String): PinVerifyResult {
        val now = clockMs()
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL_MS, 0L)
        if (lockoutUntil > now) {
            val secs = (((lockoutUntil - now) + 999L) / 1000L).toInt().coerceAtLeast(1)
            return PinVerifyResult.LockedOut(secs)
        }
        if (!hasSecurityQuestion()) {
            return PinVerifyResult.Mismatch(MAX_ATTEMPTS)
        }
        if (!verifySecurityAnswer(answer)) {
            return recordSecurityAnswerFailure(now)
        }
        if (!isValidPinFormat(newPin)) {
            return PinVerifyResult.Mismatch(MAX_ATTEMPTS)
        }
        return if (setupPin(newPin)) {
            PinVerifyResult.Success
        } else {
            PinVerifyResult.Mismatch(MAX_ATTEMPTS)
        }
    }

    private fun recordSecurityAnswerFailure(now: Long): PinVerifyResult {
        val fails = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        return if (fails >= MAX_ATTEMPTS) {
            val until = now + SECURITY_LOCKOUT_DURATION_MS
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL_MS, until)
                .apply()
            PinVerifyResult.LockedOut((SECURITY_LOCKOUT_DURATION_MS / 1000L).toInt())
        } else {
            prefs.edit().putInt(KEY_FAILED_ATTEMPTS, fails).apply()
            PinVerifyResult.Mismatch(MAX_ATTEMPTS - fails)
        }
    }

    private fun normalizeSecurityAnswer(answer: String): String =
        answer.trim().lowercase(Locale.US)

    private fun hashSecurityAnswer(normalizedAnswer: String, salt: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(salt)
        digest.update(normalizedAnswer.toByteArray(Charsets.UTF_8))
        return digest.digest()
    }

    private fun derivePinHash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } catch (_: Exception) {
            // Fallback for older providers without PBKDF2WithHmacSHA256
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        const val PIN_LENGTH = 4
        const val MIN_QUESTION_LENGTH = 3
        const val MIN_SECURITY_ANSWER_LENGTH = 3
        val PRESET_SECURITY_QUESTIONS = listOf(
            "What was your first school's name?",
            "What is your pet's name?",
            "What is your mother's maiden name?"
        )
        private const val MAX_ATTEMPTS = 5
        private const val LOCKOUT_DURATION_MS = 30_000L
        private const val SECURITY_LOCKOUT_DURATION_MS = 60_000L
        private const val PBKDF2_ITERATIONS = 100_000

        private const val PREFS_NAME = "safe_auth_prefs"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
        private const val KEY_LOCKOUT_UNTIL_MS = "lockout_until_ms"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"
        private const val KEY_SEC_QUESTION = "sec_question"
        private const val KEY_SEC_ANSWER_SALT = "sec_answer_salt"
        private const val KEY_SEC_ANSWER_HASH = "sec_answer_hash"
    }
}

/**
 * Streaming AES-256-GCM vault container encryptor/decryptor.
 *
 * Container format (`.fcenc`):
 * - 4-byte magic: `"FCV1"`
 * - 12-byte header IV
 * - 4-byte int: header ciphertext length (`N`)
 * - `N` bytes: AES-GCM encrypted UTF-8 JSON metadata (name, origin path, size, mtime, isDir, encryptedAt)
 * - 12-byte payload base IV
 * - Sequential chunks until EOF (`EOF` marker `-1` int):
 *     - 4-byte int: `chunkIndex`
 *     - 4-byte int: `chunkCipherLen`
 *     - `chunkCipherLen` bytes: AES-GCM ciphertext + 16-byte tag using `IV = baseIV XOR chunkIndex` & `AAD = chunkIndex`
 *
 * Directories are packed into a ZIP stream on encryption and unpacked with Zip Slip confinement on restore.
 */
class PrivateVaultCrypto(
    private val keyProvider: () -> SecretKey
) {

    constructor(context: Context) : this({ getOrCreateAndroidVaultKey(context) })

    private val random = SecureRandom()

    fun encryptToVault(
        source: File,
        vaultDir: File,
        originalPath: String = source.absolutePath
    ): VaultEntry {
        require(source.exists()) { "Source does not exist: ${source.name}" }
        if (!vaultDir.exists()) vaultDir.mkdirs()

        val id = UUID.randomUUID().toString().replace("-", "")
        val targetVaultFile = File(vaultDir, "$VAULT_PREFIX$id$VAULT_EXTENSION")
        val tempVaultFile = File(vaultDir, ".$VAULT_PREFIX$id.tmp")

        val key = keyProvider()
        val isDir = source.isDirectory
        val computedSize = if (isDir) computeDirSize(source) else source.length()
        val mtime = source.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
        val now = System.currentTimeMillis()

        val metaBytes = ByteArrayOutputStream().use { baos ->
            DataOutputStream(baos).use { dos ->
                dos.writeUTF(id)
                dos.writeUTF(source.name)
                dos.writeUTF(originalPath)
                dos.writeLong(computedSize)
                dos.writeLong(mtime)
                dos.writeBoolean(isDir)
                dos.writeLong(now)
            }
            baos.toByteArray()
        }

        val headerIv = ByteArray(GCM_IV_LEN).also { random.nextBytes(it) }
        val headerCipher = Cipher.getInstance(CIPHER_TRANSFORM).apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, headerIv))
            updateAAD(HEADER_AAD)
        }
        val encryptedHeader = headerCipher.doFinal(metaBytes)

        val payloadBaseIv = ByteArray(GCM_IV_LEN).also { random.nextBytes(it) }

        try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(tempVaultFile), 64 * 1024)).use { out ->
                out.write(MAGIC)
                out.write(headerIv)
                out.writeInt(encryptedHeader.size)
                out.write(encryptedHeader)
                out.write(payloadBaseIv)

                if (isDir) {
                    val chunkStream = ChunkedGcmOutputStream(out, key, payloadBaseIv)
                    ZipOutputStream(BufferedOutputStream(chunkStream, 64 * 1024)).use { zos ->
                        writeDirectoryToZip(source, source, zos)
                    }
                    chunkStream.finishContainer()
                } else {
                    BufferedInputStream(FileInputStream(source), CHUNK_SIZE).use { input ->
                        writeChunkedPayload(input, out, key, payloadBaseIv)
                    }
                }
                out.flush()
            }

            if (!tempVaultFile.renameTo(targetVaultFile)) {
                tempVaultFile.copyTo(targetVaultFile, overwrite = true)
                tempVaultFile.delete()
            }
        } catch (t: Throwable) {
            tempVaultFile.delete()
            targetVaultFile.delete()
            throw t
        }

        return VaultEntry(
            id = id,
            vaultFile = targetVaultFile,
            displayName = source.name,
            originalPath = originalPath,
            originalSize = computedSize,
            originalModified = mtime,
            isDirectory = isDir,
            encryptedAt = now
        )
    }

    fun readVaultHeader(vaultFile: File): VaultEntry? {
        if (!vaultFile.exists() || !vaultFile.isFile) return null
        return runCatching {
            val key = keyProvider()
            DataInputStream(BufferedInputStream(FileInputStream(vaultFile), 8192)).use { input ->
                val magic = ByteArray(MAGIC.size)
                input.readFully(magic)
                if (!magic.contentEquals(MAGIC)) return null

                val headerIv = ByteArray(GCM_IV_LEN)
                input.readFully(headerIv)
                val headerLen = input.readInt()
                if (headerLen <= 0 || headerLen > 256 * 1024) return null
                val headerBytes = ByteArray(headerLen)
                input.readFully(headerBytes)

                val cipher = Cipher.getInstance(CIPHER_TRANSFORM).apply {
                    init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, headerIv))
                    updateAAD(HEADER_AAD)
                }
                val plainBytes = cipher.doFinal(headerBytes)
                DataInputStream(ByteArrayInputStream(plainBytes)).use { metaIn ->
                    val id = metaIn.readUTF()
                    val displayName = metaIn.readUTF()
                    val originalPath = metaIn.readUTF()
                    val originalSize = metaIn.readLong()
                    val originalModified = metaIn.readLong()
                    val isDirectory = metaIn.readBoolean()
                    val encryptedAt = metaIn.readLong()
                    VaultEntry(
                        id = id,
                        vaultFile = vaultFile,
                        displayName = displayName,
                        originalPath = originalPath,
                        originalSize = originalSize,
                        originalModified = originalModified,
                        isDirectory = isDirectory,
                        encryptedAt = encryptedAt
                    )
                }
            }
        }.getOrNull()
    }

    fun decryptToDestination(vaultFile: File, destParentDir: File): File {
        val entry = readVaultHeader(vaultFile)
            ?: throw IllegalStateException("Unable to read encrypted vault item")
        if (!destParentDir.exists()) destParentDir.mkdirs()

        val target = PathGuard.uniqueFile(destParentDir, entry.displayName)
        return if (entry.isDirectory) {
            decryptDirectory(vaultFile, target, entry.originalModified)
        } else {
            decryptSingleFile(vaultFile, target, entry.originalModified)
        }
    }

    fun decryptToPreviewFile(entry: VaultEntry, previewTempDir: File): File {
        require(!entry.isDirectory) { "Folders cannot be previewed directly" }
        if (!previewTempDir.exists()) previewTempDir.mkdirs()
        val safeName = PathGuard.sanitizeFileName(entry.displayName, "preview_file")
        val target = File(previewTempDir, "${entry.id}_$safeName")
        if (target.exists() && target.length() == entry.originalSize && target.length() > 0L) {
            return target
        }
        return decryptSingleFile(entry.vaultFile, target, entry.originalModified)
    }

    private fun decryptSingleFile(vaultFile: File, destFile: File, originalModified: Long): File {
        val key = keyProvider()
        val tempOut = File(destFile.parentFile, ".tmp_${destFile.name}_${System.nanoTime()}")
        try {
            DataInputStream(BufferedInputStream(FileInputStream(vaultFile), 64 * 1024)).use { input ->
                val baseIv = skipHeaderAndReadBaseIv(input)
                BufferedOutputStream(FileOutputStream(tempOut), 64 * 1024).use { output ->
                    streamDecryptChunks(input, output, key, baseIv)
                    output.flush()
                }
            }
            if (!tempOut.renameTo(destFile)) {
                tempOut.copyTo(destFile, overwrite = true)
                tempOut.delete()
            }
            if (originalModified > 0L) {
                runCatching { destFile.setLastModified(originalModified) }
            }
            return destFile
        } catch (t: Throwable) {
            tempOut.delete()
            throw t
        }
    }

    private fun decryptDirectory(vaultFile: File, destDir: File, originalModified: Long): File {
        val key = keyProvider()
        if (!destDir.exists()) destDir.mkdirs()
        val destCanonical = destDir.canonicalPath

        DataInputStream(BufferedInputStream(FileInputStream(vaultFile), 64 * 1024)).use { input ->
            val baseIv = skipHeaderAndReadBaseIv(input)
            val tempZip = File.createTempFile("fcv_dir_", ".zip", destDir.parentFile)
            try {
                BufferedOutputStream(FileOutputStream(tempZip), 64 * 1024).use { zOut ->
                    streamDecryptChunks(input, zOut, key, baseIv)
                    zOut.flush()
                }
                ZipInputStream(BufferedInputStream(FileInputStream(tempZip), 64 * 1024)).use { zis ->
                    var zipEntry = zis.nextEntry
                    while (zipEntry != null) {
                        val outFile = File(destDir, zipEntry.name)
                        val outCanonical = outFile.canonicalPath
                        if (!outCanonical.startsWith(destCanonical + File.separator) && outCanonical != destCanonical) {
                            throw SecurityException("Blocked unsafe vault path: ${zipEntry.name}")
                        }
                        if (zipEntry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
                            FileOutputStream(outFile).use { fos ->
                                zis.copyTo(fos, 32 * 1024)
                            }
                            if (zipEntry.time > 0L) {
                                runCatching { outFile.setLastModified(zipEntry.time) }
                            }
                        }
                        zis.closeEntry()
                        zipEntry = zis.nextEntry
                    }
                }
            } finally {
                tempZip.delete()
            }
        }

        if (originalModified > 0L) {
            runCatching { destDir.setLastModified(originalModified) }
        }
        return destDir
    }

    private fun skipHeaderAndReadBaseIv(input: DataInputStream): ByteArray {
        val magic = ByteArray(MAGIC.size)
        input.readFully(magic)
        check(magic.contentEquals(MAGIC)) { "Invalid encrypted container header" }

        val headerIv = ByteArray(GCM_IV_LEN)
        input.readFully(headerIv)
        val headerLen = input.readInt()
        check(headerLen in 1..(256 * 1024)) { "Corrupted encrypted header length" }
        var remaining = headerLen.toLong()
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped <= 0L) {
                input.readUnsignedByte()
                remaining--
            } else {
                remaining -= skipped
            }
        }
        val baseIv = ByteArray(GCM_IV_LEN)
        input.readFully(baseIv)
        return baseIv
    }

    private fun writeChunkedPayload(
        input: InputStream,
        out: DataOutputStream,
        key: SecretKey,
        baseIv: ByteArray
    ) {
        val buffer = ByteArray(CHUNK_SIZE)
        var chunkIndex = 0
        while (true) {
            val read = readFullBuffer(input, buffer)
            if (read <= 0) break
            writeSingleEncryptedChunk(out, key, baseIv, chunkIndex, buffer, read)
            chunkIndex++
        }
        out.writeInt(EOF_MARKER)
    }

    private fun streamDecryptChunks(
        input: DataInputStream,
        output: OutputStream,
        key: SecretKey,
        baseIv: ByteArray
    ) {
        var expectedIndex = 0
        while (true) {
            val index = input.readInt()
            if (index == EOF_MARKER) break
            check(index == expectedIndex) { "Encrypted payload chunk sequence mismatch" }
            val cipherLen = input.readInt()
            check(cipherLen in 16..(CHUNK_SIZE + 64)) { "Corrupted encrypted chunk size: $cipherLen" }
            val encryptedChunk = ByteArray(cipherLen)
            input.readFully(encryptedChunk)

            val chunkIv = deriveChunkIv(baseIv, index)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORM).apply {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, chunkIv))
                updateAAD(intToBytes(index))
            }
            val plain = cipher.doFinal(encryptedChunk)
            output.write(plain)
            expectedIndex++
        }
    }

    private fun writeDirectoryToZip(rootDir: File, current: File, zos: ZipOutputStream) {
        val children = current.listFiles() ?: return
        for (child in children) {
            val relPath = child.relativeTo(rootDir).invariantSeparatorsPath
            if (child.isDirectory) {
                val entry = ZipEntry("$relPath/").apply { time = child.lastModified() }
                zos.putNextEntry(entry)
                zos.closeEntry()
                writeDirectoryToZip(rootDir, child, zos)
            } else if (child.isFile) {
                val entry = ZipEntry(relPath).apply { time = child.lastModified() }
                zos.putNextEntry(entry)
                FileInputStream(child).use { fis -> fis.copyTo(zos, 32 * 1024) }
                zos.closeEntry()
            }
        }
    }

    private fun computeDirSize(dir: File): Long {
        var total = 0L
        dir.walkTopDown().maxDepth(6).forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }

    private fun readFullBuffer(input: InputStream, buffer: ByteArray): Int {
        var total = 0
        while (total < buffer.size) {
            val n = input.read(buffer, total, buffer.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private class ChunkedGcmOutputStream(
        private val out: DataOutputStream,
        private val key: SecretKey,
        private val baseIv: ByteArray
    ) : OutputStream() {
        private val buffer = ByteArray(CHUNK_SIZE)
        private var pos = 0
        private var chunkIndex = 0
        private var finished = false

        override fun write(b: Int) {
            buffer[pos++] = b.toByte()
            if (pos == buffer.size) flushChunk()
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            var offset = off
            var remaining = len
            while (remaining > 0) {
                val space = buffer.size - pos
                val toCopy = minOf(space, remaining)
                System.arraycopy(b, offset, buffer, pos, toCopy)
                pos += toCopy
                offset += toCopy
                remaining -= toCopy
                if (pos == buffer.size) flushChunk()
            }
        }

        private fun flushChunk() {
            if (pos <= 0) return
            writeSingleEncryptedChunk(out, key, baseIv, chunkIndex, buffer, pos)
            chunkIndex++
            pos = 0
        }

        fun finishContainer() {
            if (finished) return
            flushChunk()
            out.writeInt(EOF_MARKER)
            finished = true
        }

        override fun close() {
            finishContainer()
        }
    }

    companion object {
        const val VAULT_PREFIX = "vault_"
        const val VAULT_EXTENSION = ".fcenc"

        private val MAGIC = byteArrayOf('F'.code.toByte(), 'C'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())
        private val HEADER_AAD = "FCV1_HEADER".toByteArray(Charsets.UTF_8)
        private const val CIPHER_TRANSFORM = "AES/GCM/NoPadding"
        private const val GCM_IV_LEN = 12
        private const val GCM_TAG_BITS = 128
        private const val CHUNK_SIZE = 64 * 1024
        private const val EOF_MARKER = -1

        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "files_claw_safe_master_v1"
        private const val KEY_PREFS = "safe_vault_key_prefs"
        private const val KEY_WRAPPED_DEK = "wrapped_dek_v1"
        private const val KEY_WRAPPED_IV = "wrapped_iv_v1"

        private fun writeSingleEncryptedChunk(
            out: DataOutputStream,
            key: SecretKey,
            baseIv: ByteArray,
            chunkIndex: Int,
            plainBuf: ByteArray,
            plainLen: Int
        ) {
            val chunkIv = deriveChunkIv(baseIv, chunkIndex)
            val cipher = Cipher.getInstance(CIPHER_TRANSFORM).apply {
                init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, chunkIv))
                updateAAD(intToBytes(chunkIndex))
            }
            val encrypted = cipher.doFinal(plainBuf, 0, plainLen)
            out.writeInt(chunkIndex)
            out.writeInt(encrypted.size)
            out.write(encrypted)
        }

        private fun deriveChunkIv(baseIv: ByteArray, chunkIndex: Int): ByteArray {
            val iv = baseIv.copyOf()
            val idxBytes = intToBytes(chunkIndex)
            for (i in 0 until 4) {
                iv[GCM_IV_LEN - 4 + i] = (iv[GCM_IV_LEN - 4 + i].toInt() xor idxBytes[i].toInt()).toByte()
            }
            return iv
        }

        private fun intToBytes(v: Int): ByteArray = byteArrayOf(
            (v ushr 24).toByte(),
            (v ushr 16).toByte(),
            (v ushr 8).toByte(),
            v.toByte()
        )

        @Synchronized
        fun getOrCreateAndroidVaultKey(context: Context): SecretKey {
            val prefs = context.getSharedPreferences(KEY_PREFS, Context.MODE_PRIVATE)
            val existingDekB64 = prefs.getString(KEY_WRAPPED_DEK, null)
            val existingIvB64 = prefs.getString(KEY_WRAPPED_IV, null)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val ksResult = runCatching {
                    val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                    if (!ks.containsAlias(KEYSTORE_ALIAS)) {
                        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
                        val spec = KeyGenParameterSpec.Builder(
                            KEYSTORE_ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                        )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build()
                        kg.init(spec)
                        kg.generateKey()
                    }
                    ks.getKey(KEYSTORE_ALIAS, null) as SecretKey
                }.getOrNull()

                if (ksResult != null) {
                    if (!existingDekB64.isNullOrBlank() && !existingIvB64.isNullOrBlank()) {
                        val decrypted = runCatching {
                            val cipher = Cipher.getInstance(CIPHER_TRANSFORM).apply {
                                init(
                                    Cipher.DECRYPT_MODE,
                                    ksResult,
                                    GCMParameterSpec(GCM_TAG_BITS, Base64.getDecoder().decode(existingIvB64))
                                )
                            }
                            SecretKeySpec(
                                cipher.doFinal(Base64.getDecoder().decode(existingDekB64)),
                                "AES"
                            )
                        }.getOrNull()
                        if (decrypted != null) return decrypted
                    }

                    // Generate a fresh 256-bit DEK and wrap it with AndroidKeyStore
                    val wrappedNewKey = runCatching {
                        val dekBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
                        val wrapCipher = Cipher.getInstance(CIPHER_TRANSFORM).apply {
                            init(Cipher.ENCRYPT_MODE, ksResult)
                        }
                        val wrapped = wrapCipher.doFinal(dekBytes)
                        prefs.edit()
                            .putString(KEY_WRAPPED_DEK, Base64.getEncoder().encodeToString(wrapped))
                            .putString(KEY_WRAPPED_IV, Base64.getEncoder().encodeToString(wrapCipher.iv))
                            .apply()
                        SecretKeySpec(dekBytes, "AES")
                    }.getOrNull()
                    if (wrappedNewKey != null) return wrappedNewKey
                }
            }

            // Fallback app-private key for environments without AndroidKeyStore
            if (!existingDekB64.isNullOrBlank() && existingIvB64.isNullOrBlank()) {
                val raw = Base64.getDecoder().decode(existingDekB64)
                if (raw.size == 32) return SecretKeySpec(raw, "AES")
            }
            val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
            prefs.edit()
                .putString(KEY_WRAPPED_DEK, Base64.getEncoder().encodeToString(raw))
                .remove(KEY_WRAPPED_IV)
                .apply()
            return SecretKeySpec(raw, "AES")
        }
    }
}
