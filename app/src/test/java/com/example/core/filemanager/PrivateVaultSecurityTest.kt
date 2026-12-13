package com.example.core.filemanager

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.lang.reflect.Proxy
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

class PrivateVaultSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testKey(): SecretKey {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return SecretKeySpec(bytes, "AES")
    }

    @Test
    fun encryptAndDecryptSingleFile_hidesMetadataAndRoundTripsMultiChunkBinary() {
        val key = testKey()
        val crypto = PrivateVaultCrypto(keyProvider = { key })

        val srcDir = tempFolder.newFolder("src")
        val vaultDir = tempFolder.newFolder("vault")
        val previewDir = tempFolder.newFolder("preview")
        val restoreDir = tempFolder.newFolder("restore")

        val sourceFile = File(srcDir, "secret_contract.pdf")
        val originalBytes = ByteArray(150 * 1024) { idx -> ((idx * 31) and 0xFF).toByte() }
        sourceFile.writeBytes(originalBytes)
        sourceFile.setLastModified(1_700_000_000_000L)

        val entry = crypto.encryptToVault(sourceFile, vaultDir, "/storage/emulated/0/Documents/secret_contract.pdf")

        assertTrue(entry.vaultFile.exists())
        assertTrue(entry.vaultFile.name.endsWith(PrivateVaultCrypto.VAULT_EXTENSION))
        assertFalse(entry.vaultFile.name.contains("secret_contract"))

        // Raw encrypted container must not leak original filename or path in plaintext
        val rawText = entry.vaultFile.readBytes().toString(Charsets.ISO_8859_1)
        assertTrue(rawText.startsWith("FCV1"))
        assertFalse(rawText.contains("secret_contract.pdf"))
        assertFalse(rawText.contains("/storage/emulated/0/Documents"))

        val header = crypto.readVaultHeader(entry.vaultFile)
        assertNotNull(header)
        assertEquals("secret_contract.pdf", header!!.displayName)
        assertEquals(originalBytes.size.toLong(), header.originalSize)
        assertFalse(header.isDirectory)

        val previewFile = crypto.decryptToPreviewFile(header, previewDir)
        assertArrayEquals(originalBytes, previewFile.readBytes())

        val restoredFile = crypto.decryptToDestination(entry.vaultFile, restoreDir)
        assertEquals("secret_contract.pdf", restoredFile.name)
        assertArrayEquals(originalBytes, restoredFile.readBytes())
    }

    @Test
    fun tamperedVaultPayload_failsAuthenticationTagCheck() {
        val key = testKey()
        val crypto = PrivateVaultCrypto(keyProvider = { key })
        val vaultDir = tempFolder.newFolder("vault_tamper")
        val restoreDir = tempFolder.newFolder("restore_tamper")
        val src = tempFolder.newFile("note.txt").apply {
            writeText("Private financial record")
        }

        val entry = crypto.encryptToVault(src, vaultDir)
        val raw = entry.vaultFile.readBytes()
        // Flip a byte inside the encrypted payload + GCM auth tag (before the 4-byte EOF marker)
        raw[raw.lastIndex - 6] = (raw[raw.lastIndex - 6].toInt() xor 0x5A).toByte()
        entry.vaultFile.writeBytes(raw)

        // Wrong key must also fail header decryption
        val wrongKeyCrypto = PrivateVaultCrypto(keyProvider = { testKey() })
        assertNull(wrongKeyCrypto.readVaultHeader(entry.vaultFile))

        var failedAuth = false
        try {
            crypto.decryptToDestination(entry.vaultFile, restoreDir)
        } catch (_: GeneralSecurityException) {
            failedAuth = true
        }
        assertTrue("Expected AES-GCM authentication tag verification to reject tampering", failedAuth)
    }

    @Test
    fun encryptAndDecryptDirectory_preservesNestedStructure() {
        val key = testKey()
        val crypto = PrivateVaultCrypto(keyProvider = { key })
        val vaultDir = tempFolder.newFolder("vault_dir")
        val restoreDir = tempFolder.newFolder("restore_dir")

        val secretFolder = tempFolder.newFolder("tax_docs")
        val nestedDir = File(secretFolder, "2026").apply { mkdirs() }
        File(secretFolder, "summary.txt").writeText("Annual tax summary")
        File(nestedDir, "receipt.bin").writeBytes(byteArrayOf(10, 20, 30, 40))

        val entry = crypto.encryptToVault(secretFolder, vaultDir)
        assertTrue(entry.isDirectory)

        val restoredFolder = crypto.decryptToDestination(entry.vaultFile, restoreDir)
        assertTrue(restoredFolder.isDirectory)
        assertEquals("tax_docs", restoredFolder.name)
        assertEquals("Annual tax summary", File(restoredFolder, "summary.txt").readText())
        assertArrayEquals(byteArrayOf(10, 20, 30, 40), File(restoredFolder, "2026/receipt.bin").readBytes())
    }

    @Test
    fun vaultAuthManager_enforcesPinVerificationChangeAndLockout() {
        var nowMs = 1_000_000L
        val context = FakePrefsContext()
        val auth = VaultAuthManager(context = context, clockMs = { nowMs })

        assertFalse(auth.isPinSet())
        assertFalse(auth.setupPin("123"))
        assertFalse(auth.setupPin("abcd"))
        assertTrue(auth.setupPin("2580"))
        assertTrue(auth.isPinSet())

        assertEquals(PinVerifyResult.Success, auth.verifyPin("2580"))

        // Four wrong attempts count down remaining attempts; 5th triggers 30s lockout
        for (attempt in 1..4) {
            val res = auth.verifyPin("0000")
            assertEquals(PinVerifyResult.Mismatch(5 - attempt), res)
        }
        val locked = auth.verifyPin("0000")
        assertTrue(locked is PinVerifyResult.LockedOut)
        assertEquals(30, (locked as PinVerifyResult.LockedOut).remainingSeconds)

        // Even the right PIN cannot unlock while cooldown is active
        assertTrue(auth.verifyPin("2580") is PinVerifyResult.LockedOut)

        // Advance mocked clock past cooldown -> right PIN succeeds again
        nowMs += 31_000L
        assertEquals(0, auth.remainingLockoutSeconds())
        assertEquals(PinVerifyResult.Success, auth.verifyPin("2580"))

        // Change PIN with valid current PIN and verify old PIN is rejected
        assertEquals(PinVerifyResult.Success, auth.changePin("2580", "9142"))
        assertTrue(auth.verifyPin("2580") is PinVerifyResult.Mismatch)
        assertEquals(PinVerifyResult.Success, auth.verifyPin("9142"))
    }

    @Test
    fun vaultAuthManager_detectsWeakPinsAndPersistsBiometricToggle() {
        val auth = VaultAuthManager(context = FakePrefsContext())

        assertEquals(PinStrength.WEAK_REPEATED, auth.checkPinStrength("0000"))
        assertEquals(PinStrength.WEAK_REPEATED, auth.checkPinStrength("7777"))
        assertEquals(PinStrength.WEAK_SEQUENTIAL, auth.checkPinStrength("1234"))
        assertEquals(PinStrength.WEAK_SEQUENTIAL, auth.checkPinStrength("9876"))
        assertEquals(PinStrength.STRONG, auth.checkPinStrength("2580"))
        assertEquals(PinStrength.STRONG, auth.checkPinStrength("9142"))

        assertTrue(auth.isBiometricEnabled())
        auth.setBiometricEnabled(false)
        assertFalse(auth.isBiometricEnabled())
        auth.setBiometricEnabled(true)
        assertTrue(auth.isBiometricEnabled())
    }

    @Test
    fun vaultAuthManager_securityQuestionSetupAndRecoveryWithSixtySecondLockout() {
        var nowMs = 2_000_000L
        val context = FakePrefsContext()
        val auth = VaultAuthManager(context = context, clockMs = { nowMs })

        assertTrue(auth.setupPin("2580"))
        assertFalse(auth.hasSecurityQuestion())
        assertNull(auth.getSecurityQuestion())

        // Rejects too-short answers or questions
        assertFalse(auth.setSecurityQuestion(questionId = 1, customQuestion = null, answer = "ab"))
        assertFalse(auth.setSecurityQuestion(questionId = -1, customQuestion = "Q?", answer = "Fluffy"))
        assertFalse(auth.hasSecurityQuestion())

        // Accepts preset question and normalizes trim + lowercase
        assertTrue(auth.setSecurityQuestion(questionId = 1, customQuestion = null, answer = "  Fluffy  "))
        assertTrue(auth.hasSecurityQuestion())
        assertEquals(VaultAuthManager.PRESET_SECURITY_QUESTIONS[1], auth.getSecurityQuestion())
        assertTrue(auth.verifySecurityAnswer("fluffy"))
        assertTrue(auth.verifySecurityAnswer("  FLUFFY "))
        assertFalse(auth.verifySecurityAnswer("spot"))

        // Also supports custom security question
        assertTrue(
            auth.setSecurityQuestion(
                questionId = -1,
                customQuestion = "  What city were you born in?  ",
                answer = "Seattle"
            )
        )
        assertEquals("What city were you born in?", auth.getSecurityQuestion())

        // 4 wrong answers count down; 5th triggers 60-second lockout
        for (attempt in 1..4) {
            val res = auth.verifySecurityAnswerAttempt("Portland")
            assertEquals(PinVerifyResult.Mismatch(5 - attempt), res)
        }
        val lockedOut = auth.verifySecurityAnswerAttempt("Portland")
        assertTrue(lockedOut is PinVerifyResult.LockedOut)
        assertEquals(60, (lockedOut as PinVerifyResult.LockedOut).remainingSeconds)

        // Even the right answer is blocked during cooldown
        assertFalse(auth.verifySecurityAnswer("Seattle"))
        assertTrue(auth.resetPinWithSecurityAnswer("Seattle", "9142") is PinVerifyResult.LockedOut)

        // Advance mocked clock past 60s -> recovery succeeds and updates PIN
        nowMs += 61_000L
        assertEquals(0, auth.remainingLockoutSeconds())
        assertEquals(PinVerifyResult.Success, auth.resetPinWithSecurityAnswer("  seattle ", "9142"))
        assertTrue(auth.isPinSet())
        assertTrue(auth.verifyPin("2580") is PinVerifyResult.Mismatch)
        assertEquals(PinVerifyResult.Success, auth.verifyPin("9142"))
    }

    @Test
    fun vaultFilesRemainDecryptableAfterPinResetViaSecurityQuestion() {
        val context = FakePrefsContext()
        val auth = VaultAuthManager(context = context)
        val key = testKey()
        val crypto = PrivateVaultCrypto(keyProvider = { key })

        val vaultDir = tempFolder.newFolder("vault_recover")
        val restoreDir = tempFolder.newFolder("restore_recover")
        val source = tempFolder.newFile("recovery_note.txt").apply {
            writeText("Still decryptable after PIN recovery")
        }

        val entry = crypto.encryptToVault(source, vaultDir)
        assertTrue(auth.setupPin("2580"))
        assertTrue(auth.setSecurityQuestion(0, null, "Oakwood"))
        assertEquals(PinVerifyResult.Success, auth.resetPinWithSecurityAnswer("oakwood", "7410"))

        val restored = crypto.decryptToDestination(entry.vaultFile, restoreDir)
        assertEquals("Still decryptable after PIN recovery", restored.readText())
    }

    private class FakePrefsContext : ContextWrapper(null) {
        private val prefsStore = mutableMapOf<String, MutableMap<String, Any?>>()

        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
            val data = prefsStore.getOrPut(name) { mutableMapOf() }
            lateinit var prefs: SharedPreferences
            val editor = Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)
            ) { _, method, args ->
                when (method.name) {
                    "putString" -> { data[args[0] as String] = args[1]; null }
                    "putInt" -> { data[args[0] as String] = args[1]; null }
                    "putLong" -> { data[args[0] as String] = args[1]; null }
                    "putBoolean" -> { data[args[0] as String] = args[1]; null }
                    "remove" -> { data.remove(args[0] as String); null }
                    "clear" -> { data.clear(); null }
                    "commit" -> true
                    "apply" -> Unit
                    else -> null
                }
            } as SharedPreferences.Editor

            val wrappedEditor = Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader,
                arrayOf(SharedPreferences.Editor::class.java)
            ) { proxy, method, args ->
                val result = when (method.name) {
                    "putString" -> { data[args[0] as String] = args[1]; proxy }
                    "putInt" -> { data[args[0] as String] = args[1]; proxy }
                    "putLong" -> { data[args[0] as String] = args[1]; proxy }
                    "putBoolean" -> { data[args[0] as String] = args[1]; proxy }
                    "remove" -> { data.remove(args[0] as String); proxy }
                    "clear" -> { data.clear(); proxy }
                    "commit" -> true
                    "apply" -> Unit
                    else -> editor
                }
                result
            } as SharedPreferences.Editor

            prefs = Proxy.newProxyInstance(
                SharedPreferences::class.java.classLoader,
                arrayOf(SharedPreferences::class.java)
            ) { _, method, args ->
                when (method.name) {
                    "getString" -> (data[args[0] as String] as? String) ?: (args[1] as? String)
                    "getInt" -> (data[args[0] as String] as? Int) ?: (args[1] as Int)
                    "getLong" -> (data[args[0] as String] as? Long) ?: (args[1] as Long)
                    "getBoolean" -> (data[args[0] as String] as? Boolean) ?: (args[1] as Boolean)
                    "contains" -> data.containsKey(args[0] as String)
                    "edit" -> wrappedEditor
                    else -> null
                }
            } as SharedPreferences
            return prefs
        }
    }
}
