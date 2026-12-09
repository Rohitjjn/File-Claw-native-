package com.example.domain.filemanager

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import java.io.File

/**
 * Centralized Android Scoped Storage, All-Files-Access, granular media fallback,
 * and SAF (`Android/data` & `Android/obb`) permission manager.
 */
class StoragePermissionManager(private val context: Context) {

    fun isFullStorageAccessGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE
                ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun isGranularMediaAccessGranted(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                hasPerm(Manifest.permission.READ_MEDIA_IMAGES) ||
                    hasPerm(Manifest.permission.READ_MEDIA_VIDEO) ||
                    hasPerm(Manifest.permission.READ_MEDIA_AUDIO) ||
                    hasPerm(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                hasPerm(Manifest.permission.READ_MEDIA_IMAGES) ||
                    hasPerm(Manifest.permission.READ_MEDIA_VIDEO) ||
                    hasPerm(Manifest.permission.READ_MEDIA_AUDIO)
            }
            else -> hasPerm(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun hasAnyStorageAccess(): Boolean =
        isFullStorageAccessGranted() || isGranularMediaAccessGranted()

    fun getAccessLevel(): StorageAccessLevel = when {
        isFullStorageAccessGranted() -> StorageAccessLevel.FULL_ACCESS
        isGranularMediaAccessGranted() -> StorageAccessLevel.GRANULAR_MEDIA
        else -> StorageAccessLevel.NO_ACCESS
    }

    /**
     * Runtime permissions used when MANAGE_EXTERNAL_STORAGE is unavailable (API <= 29)
     * or denied and falling back to granular media access (API 33+).
     */
    fun getFallbackOrLegacyPermissions(): Array<String> {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
            else -> arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        }
    }

    /**
     * Builds the Settings intent for Android 11+ All Files Access (`MANAGE_EXTERNAL_STORAGE`).
     */
    fun buildAllFilesAccessIntent(): Intent? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val specific = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        return if (specific.resolveActivity(context.packageManager) != null) {
            specific
        } else {
            Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        }
    }

    /**
     * Builds a SAF `ACTION_OPEN_DOCUMENT_TREE` intent pre-hinted at `Android/data` or `Android/obb`
     * when provided, allowing explicit user authorization on Android 11+ scoped folders.
     */
    fun buildOpenDocumentTreeIntent(targetSubPath: String? = null): Intent {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !targetSubPath.isNullOrBlank()) {
            buildInitialDocumentsUri(targetSubPath)?.let { initialUri ->
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, initialUri)
            }
        }
        return intent
    }

    /**
     * Builds a SAF `ACTION_OPEN_DOCUMENT_TREE` intent pre-hinted at a removable SD card or USB OTG volume.
     */
    fun buildOpenVolumeTreeIntent(volumeUuid: String? = null): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !volumeUuid.isNullOrBlank()) {
            val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
            val matched = runCatching {
                sm?.storageVolumes?.firstOrNull {
                    it.uuid.equals(volumeUuid, ignoreCase = true)
                }
            }.getOrNull()
            if (matched != null) {
                return matched.createOpenDocumentTreeIntent().apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
                }
            }
        }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !volumeUuid.isNullOrBlank()) {
            val uri = Uri.parse(
                "content://com.android.externalstorage.documents/document/${Uri.encode("$volumeUuid:")}"
            )
            intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)
        }
        return intent
    }

    /**
     * Persists read/write permissions returned from `ActivityResultContracts.OpenDocumentTree`.
     */
    fun persistTreePermission(treeUri: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return runCatching {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
            true
        }.getOrElse {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                true
            }.getOrDefault(false)
        }
    }

    fun getPersistedSafGrants(): List<SafTreeGrant> {
        return runCatching {
            context.contentResolver.persistedUriPermissions.map { perm ->
                val uri = perm.uri
                val label = runCatching {
                    DocumentFile.fromTreeUri(context, uri)?.name
                }.getOrNull() ?: uri.lastPathSegment ?: uri.toString()
                SafTreeGrant(
                    uriString = uri.toString(),
                    displayLabel = label,
                    canRead = perm.isReadPermission,
                    canWrite = perm.isWritePermission
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Finds a persisted SAF [DocumentFile] tree root covering a restricted path like
     * `/storage/emulated/0/Android/data` or `/storage/emulated/0/Android/obb` and resolves
     * its target directory node when authorized.
     */
    fun resolveAuthorizedSafDirectory(targetDir: File): DocumentFile? {
        val relative = extractRestrictedRelativePath(targetDir.absolutePath) ?: return null
        val persisted = runCatching { context.contentResolver.persistedUriPermissions }
            .getOrDefault(emptyList())
        if (persisted.isEmpty()) return null

        val normalizedRel = relative.trim('/').lowercase()
        for (perm in persisted) {
            if (!perm.isReadPermission) continue
            val rootDoc = runCatching { DocumentFile.fromTreeUri(context, perm.uri) }.getOrNull() ?: continue
            val decoded = Uri.decode(perm.uri.toString()).lowercase()
            when {
                decoded.endsWith("primary:$normalizedRel") || decoded.endsWith("/$normalizedRel") -> {
                    return rootDoc
                }
                normalizedRel.startsWith("android/data/") && decoded.endsWith("primary:android/data") -> {
                    val subSegments = relative.substringAfter("Android/data/", "")
                        .split('/')
                        .filter { it.isNotBlank() }
                    val walked = walkDocumentSegments(rootDoc, subSegments)
                    if (walked != null) return walked
                }
                normalizedRel.startsWith("android/obb/") && decoded.endsWith("primary:android/obb") -> {
                    val subSegments = relative.substringAfter("Android/obb/", "")
                        .split('/')
                        .filter { it.isNotBlank() }
                    val walked = walkDocumentSegments(rootDoc, subSegments)
                    if (walked != null) return walked
                }
                decoded.endsWith("primary:android") -> {
                    val subSegments = relative.substringAfter("Android/", "")
                        .split('/')
                        .filter { it.isNotBlank() }
                    val walked = walkDocumentSegments(rootDoc, subSegments)
                    if (walked != null) return walked
                }
                else -> {
                    val grantedRel = decoded.substringAfterLast("primary:", "")
                        .trim('/')
                        .takeIf { it.startsWith("android/") }
                    if (grantedRel != null && normalizedRel.startsWith("$grantedRel/")) {
                        val subTail = relative.drop(grantedRel.length + 1)
                        val subSegments = subTail.split('/').filter { it.isNotBlank() }
                        val walked = walkDocumentSegments(rootDoc, subSegments)
                        if (walked != null) return walked
                    }
                }
            }
        }
        return null
    }

    /**
     * Resolves a persisted SAF [DocumentFile] node inside a removable volume root (SD card / USB OTG)
     * when direct filesystem listing is restricted.
     */
    fun resolveAuthorizedSafVolumeDirectory(
        targetDir: File,
        volumeId: String,
        volumeRootPath: String
    ): DocumentFile? {
        if (volumeId.isBlank() || volumeRootPath.isBlank()) return null
        val persisted = runCatching { context.contentResolver.persistedUriPermissions }
            .getOrDefault(emptyList())
        if (persisted.isEmpty()) return null
        val cleanTarget = targetDir.absolutePath.replace('\\', '/').trimEnd('/')
        val cleanRoot = volumeRootPath.replace('\\', '/').trimEnd('/')
        if (cleanTarget != cleanRoot && !cleanTarget.startsWith("$cleanRoot/")) return null
        val relTail = cleanTarget.removePrefix(cleanRoot).trim('/')
        val docSegments = relTail.split('/').filter { it.isNotBlank() }

        val prefixMarker = "${volumeId.lowercase()}:"
        for (perm in persisted) {
            if (!perm.isReadPermission) continue
            val decoded = Uri.decode(perm.uri.toString()).lowercase()
            val afterDocId = decoded.substringAfterLast("/document/", "")
                .ifBlank { decoded.substringAfterLast("/tree/", "") }
            if (!afterDocId.startsWith(prefixMarker)) continue
            val rootDoc = runCatching { DocumentFile.fromTreeUri(context, perm.uri) }.getOrNull() ?: continue
            val grantedSub = afterDocId.removePrefix(prefixMarker).trim('/')
            if (grantedSub.isEmpty()) {
                return if (docSegments.isEmpty()) rootDoc else walkDocumentSegments(rootDoc, docSegments)
            }
            val grantedSegs = grantedSub.split('/').filter { it.isNotBlank() }
            if (docSegments.size >= grantedSegs.size &&
                docSegments.take(grantedSegs.size).map { it.lowercase() } == grantedSegs.map { it.lowercase() }
            ) {
                val remaining = docSegments.drop(grantedSegs.size)
                return if (remaining.isEmpty()) rootDoc else walkDocumentSegments(rootDoc, remaining)
            }
        }
        return null
    }

    fun listSafDirectory(treeDir: DocumentFile, showHidden: Boolean): List<FileItem> {
        val children = runCatching { treeDir.listFiles() }.getOrNull() ?: return emptyList()
        return children.mapNotNull { doc ->
            val name = doc.name ?: return@mapNotNull null
            if (!showHidden && name.startsWith(".")) return@mapNotNull null
            val ext = if (doc.isDirectory) "" else name.substringAfterLast('.', "").lowercase()
            FileItem(
                id = doc.uri.toString(),
                name = name,
                path = doc.uri.toString(),
                isDirectory = doc.isDirectory,
                sizeBytes = if (doc.isDirectory) 0L else doc.length().coerceAtLeast(0L),
                lastModifiedMs = doc.lastModified().coerceAtLeast(0L),
                extension = ext,
                mimeType = doc.type,
                contentUri = doc.uri.toString(),
                isHidden = name.startsWith("."),
                isSafDocument = true
            )
        }
    }

    private fun walkDocumentSegments(root: DocumentFile, segments: List<String>): DocumentFile? {
        var cursor: DocumentFile = root
        for (segment in segments) {
            val next = cursor.findFile(segment) ?: return null
            if (!next.isDirectory) return null
            cursor = next
        }
        return cursor
    }

    private fun hasPerm(permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

    companion object {
        /**
         * Returns true on Android 11+ (API 30+) when [path] points to `Android/data` or `Android/obb`
         * (or inside them), where direct `java.io.File.listFiles()` is blocked by Scoped Storage.
         */
        fun isScopedRestrictedDirectoryPath(
            path: String,
            sdkInt: Int = Build.VERSION.SDK_INT
        ): Boolean {
            if (sdkInt < Build.VERSION_CODES.R) return false
            return extractRestrictedRelativePath(path) != null
        }

        fun extractRestrictedRelativePath(path: String): String? {
            val normalized = path.replace('\\', '/')
            val markers = listOf("Android/data", "Android/obb")
            for (marker in markers) {
                val idx = normalized.indexOf("/$marker", ignoreCase = true)
                if (idx >= 0) {
                    val tail = normalized.substring(idx + 1)
                    if (tail.equals(marker, ignoreCase = true) ||
                        tail.startsWith("$marker/", ignoreCase = true)
                    ) {
                        return tail
                    }
                }
            }
            return null
        }

        fun buildInitialDocumentsUri(relativePath: String): Uri? {
            val clean = relativePath.trim('/').ifBlank { return null }
            val docId = "primary:$clean"
            return Uri.parse(
                "content://com.android.externalstorage.documents/document/${Uri.encode(docId)}"
            )
        }
    }
}
