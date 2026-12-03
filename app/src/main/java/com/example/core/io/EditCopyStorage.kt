package com.example.core.io

import com.example.core.security.PathGuard
import java.io.File

/**
 * Resolves non-destructive copy destinations for user-edited Markdown and TXT files.
 *
 * Edits from an external/original `.md` or `.txt` file never overwrite the original; instead, they
 * materialize a working copy inside `File Claw/Md Files` or `File Claw/Txt Files` and route
 * subsequent edits to that single working copy in place.
 */
object EditCopyStorage {

    val MARKDOWN_EXTENSIONS: Set<String> = setOf("md", "markdown", "mdown", "mkd", "mdx", "rmd")
    val COPY_MANAGED_TEXT_EXTENSIONS: Set<String> = setOf("txt")

    const val ROOT_FOLDER_NAME = "File Claw"
    const val MD_FOLDER_NAME = "Md Files"
    const val TXT_FOLDER_NAME = "Txt Files"

    data class SaveTarget(
        val file: File,
        val isCopyFlow: Boolean,
        val createdNewCopy: Boolean,
        val folderName: String?
    )

    fun isNonDestructiveCopyExtension(extension: String): Boolean {
        val ext = extension.lowercase().trimStart('.')
        return ext in MARKDOWN_EXTENSIONS || ext in COPY_MANAGED_TEXT_EXTENSIONS
    }

    fun folderNameForExtension(extension: String): String? {
        val ext = extension.lowercase().trimStart('.')
        return when {
            ext in MARKDOWN_EXTENSIONS -> MD_FOLDER_NAME
            ext in COPY_MANAGED_TEXT_EXTENSIONS -> TXT_FOLDER_NAME
            else -> null
        }
    }

    fun managedFolder(rootDir: File, extension: String): File? {
        val folderName = folderNameForExtension(extension) ?: return null
        return File(File(rootDir, ROOT_FOLDER_NAME), folderName)
    }

    fun isInsideManagedFolder(file: File, candidateRoots: List<File>): Boolean {
        val canonicalPath = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        for (root in candidateRoots) {
            val mdFolder = File(File(root, ROOT_FOLDER_NAME), MD_FOLDER_NAME)
            val txtFolder = File(File(root, ROOT_FOLDER_NAME), TXT_FOLDER_NAME)
            if (PathGuard.isInside(mdFolder, file) || PathGuard.isInside(txtFolder, file)) {
                return true
            }
        }
        val normalized = canonicalPath.replace('\\', '/')
        return normalized.contains("/$ROOT_FOLDER_NAME/$MD_FOLDER_NAME/") ||
            normalized.contains("/$ROOT_FOLDER_NAME/$TXT_FOLDER_NAME/")
    }

    fun resolveSaveDestination(
        sourceFile: File,
        extension: String,
        preferredRoots: List<File>,
        linkedCopyPath: String? = null,
        dirWritableChecker: (File) -> Boolean = ::isDirectoryWritable
    ): SaveTarget {
        val normalizedExt = extension.lowercase().trimStart('.').ifEmpty { sourceFile.extension.lowercase() }
        val folderName = folderNameForExtension(normalizedExt)
            ?: return SaveTarget(sourceFile, isCopyFlow = false, createdNewCopy = false, folderName = null)

        // Already editing a working copy inside File Claw/{Md Files, Txt Files}: update it in place.
        if (isInsideManagedFolder(sourceFile, preferredRoots)) {
            return SaveTarget(
                file = sourceFile,
                isCopyFlow = true,
                createdNewCopy = false,
                folderName = folderName
            )
        }

        // Reuse an existing linked working copy if it is still valid inside the managed folder.
        if (!linkedCopyPath.isNullOrBlank()) {
            val linkedFile = File(linkedCopyPath)
            val parent = linkedFile.parentFile
            if (linkedFile.isFile && isInsideManagedFolder(linkedFile, preferredRoots) &&
                parent != null && dirWritableChecker(parent)
            ) {
                return SaveTarget(
                    file = linkedFile,
                    isCopyFlow = true,
                    createdNewCopy = false,
                    folderName = folderName
                )
            }
        }

        // Create a fresh working copy inside the first writable File Claw subfolder.
        val targetDir = preferredRoots.firstNotNullOfOrNull { root ->
            val dir = File(File(root, ROOT_FOLDER_NAME), folderName)
            if ((dir.isDirectory || dir.mkdirs()) && dirWritableChecker(dir)) dir else null
        } ?: throw IllegalStateException("No writable directory available for $ROOT_FOLDER_NAME/$folderName")

        val safeBaseName = buildTargetFileName(sourceFile.name, normalizedExt)
        val uniqueTarget = allocateUniqueFile(targetDir, safeBaseName, normalizedExt)
        return SaveTarget(
            file = uniqueTarget,
            isCopyFlow = true,
            createdNewCopy = true,
            folderName = folderName
        )
    }

    private fun buildTargetFileName(rawName: String, normalizedExt: String): String {
        val trimmed = rawName.substringAfterLast(" > ").trim()
        val sanitized = PathGuard.sanitizeFileName(trimmed, "document.$normalizedExt")
        val existingExt = sanitized.substringAfterLast('.', "").lowercase()
        return if (existingExt.isEmpty()) "$sanitized.$normalizedExt" else sanitized
    }

    internal fun allocateUniqueFile(dir: File, fileName: String, fallbackExt: String): File {
        val candidate = File(dir, fileName)
        if (!candidate.exists()) return candidate

        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0 && dot < fileName.length - 1) fileName.substring(dot + 1) else fallbackExt

        for (index in 1..999) {
            val numbered = File(dir, "$stem ($index).$ext")
            if (!numbered.exists()) return numbered
        }
        return File(dir, "${stem}_${System.currentTimeMillis()}.$ext")
    }

    private fun isDirectoryWritable(dir: File): Boolean {
        if (!dir.isDirectory) return false
        return runCatching {
            val probe = File.createTempFile(".fc_probe_", ".tmp", dir)
            probe.delete()
            true
        }.getOrDefault(false)
    }
}
