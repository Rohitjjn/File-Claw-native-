package com.example.core.io

import com.example.core.security.PathGuard
import java.io.File

/**
 * Future-proof non-destructive edit workspace coordinator.
 *
 * Original files opened from user storage or content URIs are never overwritten when edited.
 * Instead, each editable format family maps to an organized working-copy folder under
 * `File Claw/` (`Md Files`, `Txt Files`, and pre-registered folders for future Word, Spreadsheet,
 * and Code editors). Repeated edits against either the copy or the original always resolve to
 * that single canonical working copy so folders stay clean and clutter-free.
 */
object EditCopyStorage {

    val MARKDOWN_EXTENSIONS: Set<String> = setOf("md", "markdown", "mdown", "mkd", "mdx", "rmd")
    val COPY_MANAGED_TEXT_EXTENSIONS: Set<String> = setOf("txt")
    val FUTURE_WORD_EXTENSIONS: Set<String> = setOf("docx", "docm", "dotx", "dotm", "doc")
    val FUTURE_SPREADSHEET_EXTENSIONS: Set<String> = setOf("csv", "tsv", "psv")
    val FUTURE_CODE_EXTENSIONS: Set<String> = setOf(
        "json", "xml", "html", "htm", "js", "ts", "css", "yaml", "yml",
        "ini", "conf", "sh", "py", "java", "kt", "c", "cpp", "h", "sql", "log"
    )

    const val ROOT_FOLDER_NAME = "File Claw"
    const val MD_FOLDER_NAME = "Md Files"
    const val TXT_FOLDER_NAME = "Txt Files"
    const val WORD_FOLDER_NAME = "Word Files"
    const val SPREADSHEET_FOLDER_NAME = "Spreadsheets"
    const val CODE_FOLDER_NAME = "Code & Data"

    /** Declarative format policy so future editable formats plug in with zero per-screen branching. */
    data class WorkspaceFormatSpec(
        val id: String,
        val folderName: String,
        val extensions: Set<String>,
        val copyOnSaveEnabled: Boolean
    )

    val REGISTERED_WORKSPACES: List<WorkspaceFormatSpec> = listOf(
        WorkspaceFormatSpec("markdown", MD_FOLDER_NAME, MARKDOWN_EXTENSIONS, copyOnSaveEnabled = true),
        WorkspaceFormatSpec("text", TXT_FOLDER_NAME, COPY_MANAGED_TEXT_EXTENSIONS, copyOnSaveEnabled = true),
        WorkspaceFormatSpec("word", WORD_FOLDER_NAME, FUTURE_WORD_EXTENSIONS, copyOnSaveEnabled = false),
        WorkspaceFormatSpec("spreadsheet", SPREADSHEET_FOLDER_NAME, FUTURE_SPREADSHEET_EXTENSIONS, copyOnSaveEnabled = false),
        WorkspaceFormatSpec("code", CODE_FOLDER_NAME, FUTURE_CODE_EXTENSIONS, copyOnSaveEnabled = false)
    )

    data class SaveTarget(
        val file: File,
        val isCopyFlow: Boolean,
        val createdNewCopy: Boolean,
        val folderName: String?
    )

    fun workspaceSpecFor(extension: String, includeDisabled: Boolean = false): WorkspaceFormatSpec? {
        val ext = extension.lowercase().trimStart('.')
        return REGISTERED_WORKSPACES.firstOrNull { spec ->
            ext in spec.extensions && (includeDisabled || spec.copyOnSaveEnabled)
        }
    }

    fun isNonDestructiveCopyExtension(extension: String): Boolean =
        workspaceSpecFor(extension, includeDisabled = false) != null

    fun folderNameForExtension(extension: String): String? =
        workspaceSpecFor(extension, includeDisabled = false)?.folderName

    fun managedFolder(rootDir: File, extension: String): File? {
        val folderName = folderNameForExtension(extension) ?: return null
        return File(File(rootDir, ROOT_FOLDER_NAME), folderName)
    }

    /** Stable preference lookup key combining canonical file path and optional content URI. */
    fun sourceLinkKeys(file: File, sourceUri: String? = null): List<String> = buildList {
        val canonical = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        add("path:$canonical")
        add(canonical)
        if (!sourceUri.isNullOrBlank()) {
            add("uri:$sourceUri")
        }
    }.distinct()

    fun isInsideManagedFolder(file: File, candidateRoots: List<File>): Boolean {
        val canonicalPath = runCatching { file.canonicalPath }.getOrElse { file.absolutePath }
        val knownFolders = REGISTERED_WORKSPACES.map { it.folderName }.distinct()
        for (root in candidateRoots) {
            val workspaceRoot = File(root, ROOT_FOLDER_NAME)
            for (folderName in knownFolders) {
                if (PathGuard.isInside(File(workspaceRoot, folderName), file)) {
                    return true
                }
            }
        }
        val normalized = canonicalPath.replace('\\', '/')
        return knownFolders.any { folderName ->
            normalized.contains("/$ROOT_FOLDER_NAME/$folderName/")
        }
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

        // Already editing a working copy inside File Claw/<Format Folder>: update it in place.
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
