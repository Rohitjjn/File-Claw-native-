package com.example.core.security

import com.example.data.filemanager.TrashVaultPolicy
import java.io.File
import java.util.Locale

enum class PathMutationOp(val label: String) {
    CREATE_FOLDER("create folder"),
    DELETE("delete"),
    TRASH("move to Trash"),
    RENAME("rename"),
    MOVE_SOURCE("move"),
    MOVE_DEST("move into"),
    COPY_SOURCE("copy"),
    COPY_DEST("copy into"),
    COMPRESS_SOURCE("compress"),
    COMPRESS_DEST("compress into"),
    EXTRACT_DEST("extract into"),
    DROP_DEST("drop into"),
    MOVE_TO_SAFE("move to Private Safe"),
    PURGE_TRASH_ITEM("delete from Trash"),
    RESTORE_TRASH_ITEM("restore from Trash")
}

data class PathSafetyVerdict(
    val allowed: Boolean,
    val reason: String? = null
)

object PathGuard {

    private const val MAX_NAME = 120

    private val PROTECTED_SYSTEM_PREFIXES = listOf(
        "/system",
        "/vendor",
        "/product",
        "/apex",
        "/proc",
        "/sys",
        "/dev",
        "/oem",
        "/odm",
        "/mnt/vendor",
        "/mnt/product",
        "/data/data",
        "/data/user",
        "/data/user_de",
        "/data/system",
        "/data/app",
        "/data/misc",
        "/data/local"
    )

    private val STANDARD_TOP_FOLDER_NAMES = setOf(
        "dcim",
        "pictures",
        "movies",
        "music",
        "download",
        "downloads",
        "documents",
        "alarms",
        "notifications",
        "ringtones",
        "podcasts",
        "audiobooks",
        "recordings"
    )

    private val SYSTEM_JUNK_FOLDER_NAMES = setOf(
        "lost.dir",
        ".android_secure",
        "system volume information",
        "\$recycle.bin",
        ".trashes",
        ".spotlight-v100"
    )

    private val INTERNAL_PROTECTED_SEGMENTS = setOf(
        "private_safe",
        "safe_preview_tmp",
        "saf_preview_tmp"
    )

    private val VOLUME_ID_REGEX = Regex("^[0-9a-fA-F]{4}-[0-9a-fA-F]{4}$")
    private val EMULATED_USER_REGEX = Regex("^\\d+$")

    /**
     * Turns an untrusted display name (from a content:// provider or an archive) into a safe single
     * path segment: no separators, control characters, or leading dots; bounded length; extension kept.
     */
    fun sanitizeFileName(raw: String?, fallback: String = "file"): String {
        // Keep only the last path segment: a display name must never carry directories.
        val base = (raw ?: "").substringAfterLast('/').substringAfterLast('\\')
        var s = base.replace(Regex("[\\u0000-\\u001F\\u007F:*?\"<>|]"), "_").trim()
        s = s.trim('.', ' ')
        if (s.isEmpty() || s.all { it == '_' }) return fallback
        if (s.length > MAX_NAME) {
            val dot = s.lastIndexOf('.')
            val ext = if (dot > 0 && s.length - dot <= 12) s.substring(dot) else ""
            s = s.substring(0, MAX_NAME - ext.length) + ext
        }
        return s
    }

    /** Returns a file in [dir] that does not exist yet: `name.ext`, `name (1).ext`, `name (2).ext` ... */
    fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists() && i < 10_000) {
            f = File(dir, "$base ($i)$ext")
            i++
        }
        return f
    }

    /** True when [candidate] resolves (after symlinks and `..`) to a location inside [root]. */
    fun isInside(root: File, candidate: File): Boolean {
        return try {
            val r = root.canonicalFile.path
            val c = candidate.canonicalFile.path
            c == r || c.startsWith(if (r.endsWith(File.separator)) r else r + File.separator)
        } catch (e: java.io.IOException) {
            false
        }
    }

    /** Stable, collision-resistant cache key for a path (replaces `String.hashCode()` keys). */
    fun cacheKey(path: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
        return md.take(12).joinToString("") { "%02x".format(it) }
    }

    fun isVolumeRootPath(path: String?): Boolean {
        val norm = normalizePath(path).lowercase(Locale.US)
        if (norm.isEmpty()) return false
        if (norm == "/" || norm == "/storage" || norm == "/storage/emulated" || norm == "/sdcard" || norm == "/storage/self" || norm == "/storage/self/primary") {
            return true
        }
        val parts = norm.split('/').filter { it.isNotEmpty() }
        if (parts.size == 3 && parts[0] == "storage" && parts[1] == "emulated" && EMULATED_USER_REGEX.matches(parts[2])) {
            return true
        }
        if (parts.size == 2 && parts[0] == "storage" && parts[1] != "emulated" && parts[1] != "self") {
            return true
        }
        if (parts.size == 3 && parts[0] == "mnt" && parts[1] == "media_rw") {
            return true
        }
        return false
    }

    fun isRestrictedAndroidSubtree(file: File): Boolean {
        val rawNorm = normalizePath(file.absolutePath).lowercase(Locale.US)
        val canonNorm = normalizePath(runCatching { file.canonicalFile.path }.getOrElse { file.absolutePath }).lowercase(Locale.US)
        return listOf(rawNorm, canonNorm).any { lower ->
            lower.endsWith("/android") ||
                lower.endsWith("/android/data") ||
                lower.contains("/android/data/") ||
                lower.endsWith("/android/obb") ||
                lower.contains("/android/obb/")
        }
    }

    fun isSystemJunkFolderName(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        return name.trim().lowercase(Locale.US) in SYSTEM_JUNK_FOLDER_NAMES
    }

    fun isProtectedFolder(file: File): Boolean {
        if (file.exists() && file.isFile) return false
        val rawNorm = normalizePath(file.absolutePath)
        val canonNorm = normalizePath(runCatching { file.canonicalFile.path }.getOrElse { file.absolutePath })
        val candidates = if (canonNorm != rawNorm) listOf(rawNorm, canonNorm) else listOf(rawNorm)
        for (candidate in candidates) {
            if (candidate.isEmpty()) continue
            val lower = candidate.lowercase(Locale.US)
            if (isVolumeRootPath(lower)) return true
            if (PROTECTED_SYSTEM_PREFIXES.any { prefix -> lower == prefix || lower.startsWith("$prefix/") }) {
                return true
            }
            if (lower.endsWith("/android") ||
                lower.endsWith("/android/data") ||
                lower.contains("/android/data/") ||
                lower.endsWith("/android/obb") ||
                lower.contains("/android/obb/")
            ) {
                return true
            }
            val segments = lower.split('/').filter { it.isNotEmpty() }
            if (segments.any { it in INTERNAL_PROTECTED_SEGMENTS }) return true
            val folderName = lower.substringAfterLast('/', "")
            if (folderName in SYSTEM_JUNK_FOLDER_NAMES) return true
            val parentPath = lower.substringBeforeLast('/', "")
            if (isVolumeRootPath(parentPath) && (folderName in STANDARD_TOP_FOLDER_NAMES || folderName == "android")) {
                return true
            }
        }
        return false
    }

    fun protectedBlockedDialogMessage(file: File): String {
        val display = file.name.ifBlank { file.absolutePath }
        return "$display is a protected system folder and can't be changed."
    }

    /**
     * Centralized safety gate for mutating/destructive file operations.
     * - Blocks system partitions (`/system`, `/vendor`, `/product`, `/apex`, `/proc`, `/sys`, `/dev`, `/data/data`, `/data/user`, `/data/system`, etc.)
     * - Blocks volume roots, standard top-level folders (folder itself, not contents), and system junk folders
     * - Blocks scoped-storage restricted roots (`Android/data`, `Android/obb`, `/Android` root)
     * - Explicitly ALLOWS `Android/media` (WhatsApp / WhatsApp Business media)
     * - Allows `COPY_SOURCE` out of protected standard top-level folders (except `Android`, `Android/data`, `Android/obb`, system partitions, junk, Trash/Safe)
     * - Blocks internal vault/trash/temp directories (`private_safe`, `file_trash`, `.FileClawTrash`, `safe_preview_tmp`, `saf_preview_tmp`)
     *   except when purging or restoring items strictly inside Trash via [PathMutationOp.PURGE_TRASH_ITEM] / [PathMutationOp.RESTORE_TRASH_ITEM].
     */
    fun evaluateMutationTarget(
        target: File,
        operation: PathMutationOp,
        appProtectedRoots: Collection<File> = emptyList()
    ): PathSafetyVerdict {
        val rawNorm = normalizePath(target.absolutePath)
        val canonNorm = normalizePath(runCatching { target.canonicalFile.path }.getOrElse { target.absolutePath })
        val candidates = if (canonNorm != rawNorm) listOf(rawNorm, canonNorm) else listOf(rawNorm)

        if (candidates.any { it.isEmpty() || it == "/" }) {
            return PathSafetyVerdict(false, "Cannot ${operation.label} system root directory")
        }

        // Allow purging/restoring individual items strictly inside a Trash folder (never Trash root itself)
        if (operation == PathMutationOp.PURGE_TRASH_ITEM || operation == PathMutationOp.RESTORE_TRASH_ITEM) {
            val isTrashEntry = candidates.any { isManagedTrashDescendant(it, appProtectedRoots) }
            val isTrashRoot = candidates.any { isManagedTrashRoot(it, appProtectedRoots) }
            if (isTrashEntry && !isTrashRoot) {
                return PathSafetyVerdict(true)
            }
            return PathSafetyVerdict(false, "Item is outside managed Trash")
        }

        val protectedRootNorms = appProtectedRoots.map { rootFile ->
            normalizePath(runCatching { rootFile.canonicalFile.path }.getOrElse { rootFile.absolutePath })
        }.filter { it.isNotEmpty() }

        for (candidate in candidates) {
            val lower = candidate.lowercase(Locale.US)

            if (protectedRootNorms.any { root ->
                    lower == root.lowercase(Locale.US) ||
                        lower.startsWith("${root.lowercase(Locale.US)}/")
                }
            ) {
                return PathSafetyVerdict(false, "Cannot ${operation.label} protected app storage")
            }

            if (TrashVaultPolicy.isTrashPath(candidate) || isManagedTrashRoot(candidate, appProtectedRoots) || isManagedTrashDescendant(candidate, appProtectedRoots)) {
                return PathSafetyVerdict(false, "Cannot ${operation.label} Trash folder items directly")
            }

            val segments = lower.split('/').filter { it.isNotEmpty() }
            if (segments.any { it in INTERNAL_PROTECTED_SEGMENTS }) {
                return PathSafetyVerdict(false, "Cannot ${operation.label} Private Safe or internal temp files")
            }

            if (PROTECTED_SYSTEM_PREFIXES.any { prefix -> lower == prefix || lower.startsWith("$prefix/") }) {
                return PathSafetyVerdict(false, "System directory is read-only and protected")
            }

            // Scoped storage: allow Android/media, block Android/data, Android/obb, and /Android root
            if (lower.endsWith("/android")) {
                return PathSafetyVerdict(false, "The Android folder root is protected")
            }
            if (lower.contains("/android/data/") || lower.endsWith("/android/data")) {
                return PathSafetyVerdict(false, "Android/data is protected by scoped storage")
            }
            if (lower.contains("/android/obb/") || lower.endsWith("/android/obb")) {
                return PathSafetyVerdict(false, "Android/obb is protected by scoped storage")
            }

            // If creating a subfolder directly inside /Android (anything other than Android/media is blocked)
            if (operation == PathMutationOp.CREATE_FOLDER) {
                val parentLower = lower.substringBeforeLast('/', "")
                val childName = lower.substringAfterLast('/', "")
                if (parentLower.endsWith("/android") && childName != "media") {
                    return PathSafetyVerdict(false, "Cannot create folders directly inside /Android")
                }
            }

            // Block volume roots (except normal destination picker Copy/Move/Compress/Extract into mounted user volume root like /storage/emulated/0),
            // and block all operations on system junk folders
            if (segments.any { it in SYSTEM_JUNK_FOLDER_NAMES }) {
                return PathSafetyVerdict(false, protectedBlockedDialogMessage(target))
            }

            if (isVolumeRootPath(lower)) {
                val isMountRoot = lower == "/storage" || lower == "/storage/emulated" || lower == "/storage/self"
                val allowAsDest = !isMountRoot && when (operation) {
                    PathMutationOp.COPY_DEST,
                    PathMutationOp.MOVE_DEST,
                    PathMutationOp.COMPRESS_DEST,
                    PathMutationOp.EXTRACT_DEST,
                    PathMutationOp.CREATE_FOLDER -> true
                    else -> false
                }
                if (!allowAsDest) {
                    return PathSafetyVerdict(false, protectedBlockedDialogMessage(target))
                }
            }

            val folderName = lower.substringAfterLast('/', "")
            val parentLower = lower.substringBeforeLast('/', "")
            val isDirectStandardTopFolder = !(target.exists() && target.isFile) &&
                isVolumeRootPath(parentLower) &&
                folderName in STANDARD_TOP_FOLDER_NAMES

            if (isDirectStandardTopFolder) {
                when (operation) {
                    PathMutationOp.DELETE,
                    PathMutationOp.TRASH,
                    PathMutationOp.RENAME,
                    PathMutationOp.MOVE_SOURCE,
                    PathMutationOp.MOVE_TO_SAFE,
                    PathMutationOp.COMPRESS_SOURCE -> {
                        return PathSafetyVerdict(false, protectedBlockedDialogMessage(target))
                    }
                    PathMutationOp.COPY_SOURCE,
                    PathMutationOp.COPY_DEST,
                    PathMutationOp.MOVE_DEST,
                    PathMutationOp.COMPRESS_DEST,
                    PathMutationOp.EXTRACT_DEST,
                    PathMutationOp.DROP_DEST,
                    PathMutationOp.CREATE_FOLDER,
                    PathMutationOp.PURGE_TRASH_ITEM,
                    PathMutationOp.RESTORE_TRASH_ITEM -> Unit
                }
            }
        }

        return PathSafetyVerdict(true)
    }

    fun evaluateMutationBatch(
        targets: Collection<File>,
        operation: PathMutationOp,
        appProtectedRoots: Collection<File> = emptyList()
    ): PathSafetyVerdict {
        for (target in targets) {
            val verdict = evaluateMutationTarget(target, operation, appProtectedRoots)
            if (!verdict.allowed) return verdict
        }
        return PathSafetyVerdict(true)
    }

    fun requireMutationAllowed(
        target: File,
        operation: PathMutationOp,
        appProtectedRoots: Collection<File> = emptyList()
    ) {
        val verdict = evaluateMutationTarget(target, operation, appProtectedRoots)
        if (!verdict.allowed) {
            throw SecurityException(verdict.reason ?: "Protected path cannot be modified")
        }
    }

    private fun normalizePath(path: String?): String {
        if (path.isNullOrBlank()) return ""
        val cleaned = path.replace('\\', '/').trimEnd('/')
        return if (cleaned.isEmpty() && path.startsWith("/")) "/" else cleaned
    }

    private fun isManagedTrashRoot(normPath: String, appProtectedRoots: Collection<File>): Boolean {
        val lower = normPath.lowercase(Locale.US)
        if (lower.endsWith("/.fileclawtrash") && TrashVaultPolicy.isTrashPath(normPath)) return true
        if (lower.endsWith("/files/file_trash")) return true
        return appProtectedRoots.any { rootFile ->
            val rLower = normalizePath(runCatching { rootFile.canonicalFile.path }.getOrElse { rootFile.absolutePath }).lowercase(Locale.US)
            (rLower.endsWith("/file_trash") || rLower.endsWith("/.fileclawtrash")) && lower == rLower
        }
    }

    private fun isManagedTrashDescendant(normPath: String, appProtectedRoots: Collection<File>): Boolean {
        val lower = normPath.lowercase(Locale.US)
        if (TrashVaultPolicy.isTrashPath(normPath) && !isManagedTrashRoot(normPath, appProtectedRoots)) {
            return true
        }
        return appProtectedRoots.any { rootFile ->
            val rLower = normalizePath(runCatching { rootFile.canonicalFile.path }.getOrElse { rootFile.absolutePath }).lowercase(Locale.US)
            (rLower.endsWith("/file_trash") || rLower.endsWith("/.fileclawtrash")) && lower.startsWith("$rLower/")
        }
    }
}

