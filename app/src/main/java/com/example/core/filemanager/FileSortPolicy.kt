package com.example.core.filemanager

import com.example.domain.filemanager.FileItem
import com.example.ui.filemanager.FileManagerCategory
import com.example.ui.filemanager.FileSortOption
import com.example.ui.filemanager.MediaEntry
import com.example.ui.filemanager.TrashSortOption
import java.util.Locale

/**
 * Single pure-Kotlin source of truth for File Manager sorting semantics, defaults,
 * timestamp unit conversion, and legacy arrival-order preference migration.
 */
object FileSortPolicy {

    /**
     * Explicit MediaStore boundary conversion: `MediaStore.DATE_MODIFIED` is stored in seconds
     * while `File.lastModified()` and domain models use milliseconds.
     * Never multiplies arbitrary small millisecond timestamps inside comparators.
     */
    fun mediaStoreSecondsToMs(seconds: Long): Long =
        if (seconds > 0L) seconds * 1000L else 0L

    /**
     * Reconciles a MediaStore seconds timestamp against an optional filesystem millisecond
     * timestamp so stale/missing MediaStore metadata never yields an inconsistent modified time.
     */
    fun reconcileModifiedTimestampMs(
        mediaStoreModifiedSec: Long,
        fileLastModifiedMs: Long = 0L
    ): Long {
        if (fileLastModifiedMs > 0L) return fileLastModifiedMs
        return mediaStoreSecondsToMs(mediaStoreModifiedSec)
    }

    /** Versioned schema marker: v31 restores FILENAME_MIXED (`↓filename`) as the subfolder default. */
    const val SORT_PREFS_SCHEMA_VERSION = 31

    fun defaultSortForCategory(@Suppress("UNUSED_PARAMETER") category: FileManagerCategory): FileSortOption =
        FileSortOption.DATE_DESC

    fun defaultSortForSystemApps(): FileSortOption = FileSortOption.NAME_ASC

    fun defaultSortForInternalStorageRoot(): FileSortOption = FileSortOption.NAME_ASC

    fun defaultSortForSubfolder(): FileSortOption = FileSortOption.FILENAME_MIXED

    fun defaultSortForTrash(): TrashSortOption = TrashSortOption.DATE_DESC

    fun allowedSortOptionsForAlbum(): List<FileSortOption> =
        listOf(FileSortOption.DATE_DESC, FileSortOption.DATE_ASC)

    /** Round 31 menu contract for Videos, Audio, Documents, APKs, and Archives. */
    fun allowedSortOptionsForCategory(): List<FileSortOption> =
        listOf(FileSortOption.DATE_DESC, FileSortOption.DATE_ASC, FileSortOption.NAME_ASC)

    /** Round 31 menu contract for System Apps (Name A–Z only). */
    fun allowedSortOptionsForSystemApps(): List<FileSortOption> =
        listOf(FileSortOption.NAME_ASC)

    /** Round 31 menu contract for Internal Storage root and subfolders (retains ↓filename mixed mode). */
    fun allowedSortOptionsForFolders(): List<FileSortOption> =
        listOf(
            FileSortOption.FILENAME_MIXED,
            FileSortOption.NAME_ASC,
            FileSortOption.DATE_DESC,
            FileSortOption.DATE_ASC
        )

    /** Round 31 menu contract for Trash (retains Time to deletion). */
    fun allowedSortOptionsForTrash(): List<TrashSortOption> =
        listOf(
            TrashSortOption.DATE_DESC,
            TrashSortOption.DATE_ASC,
            TrashSortOption.NAME_ASC,
            TrashSortOption.TIME_TO_DELETION
        )

    /** Ensures photo albums always stay on Date ↓ (default) or Date ↑ even after legacy prefs. */
    fun normalizeAlbumSortOption(option: FileSortOption): FileSortOption =
        if (option == FileSortOption.DATE_ASC) FileSortOption.DATE_ASC else FileSortOption.DATE_DESC

    /** Migrates removed legacy category options (SIZE_DESC, TYPE, FILENAME_MIXED) to DATE_DESC. */
    fun normalizeCategorySortOption(option: FileSortOption): FileSortOption =
        if (option in allowedSortOptionsForCategory()) option else FileSortOption.DATE_DESC

    /** System Apps menu exposes only Name (A–Z). */
    fun normalizeSystemAppsSortOption(@Suppress("UNUSED_PARAMETER") option: FileSortOption): FileSortOption =
        FileSortOption.NAME_ASC

    /** Keeps FILENAME_MIXED (`↓filename`) valid for folders while migrating removed legacy options to NAME_ASC. */
    fun normalizeFolderSortOption(option: FileSortOption): FileSortOption =
        if (option in allowedSortOptionsForFolders()) option else FileSortOption.NAME_ASC

    /** Migrates removed legacy Trash options (SIZE_DESC) to DATE_DESC while preserving Time to deletion. */
    fun normalizeTrashSortOption(option: TrashSortOption): TrashSortOption =
        if (option in allowedSortOptionsForTrash()) option else TrashSortOption.DATE_DESC

    /** Legacy arrival-order overrides must never hijack Date ↓ or Date ↑ sorting. */
    fun shouldMigrateLegacyArrivalPreference(savedArrivalEnabled: Boolean): Boolean =
        savedArrivalEnabled

    /**
     * Sorts [MediaEntry] items strictly according to [sortOption] using actual modified
     * timestamps for Date ↓ / Date ↑ (never DATE_ADDED or first-seen arrival timestamps).
     * Tie-breaking matches MediaStore SQL `_ID` direction so multi-page ordering stays stable.
     */
    fun sortMediaEntries(
        entries: List<MediaEntry>,
        sortOption: FileSortOption
    ): List<MediaEntry> {
        if (entries.size <= 1) return entries
        val comparator = when (sortOption) {
            FileSortOption.NAME_ASC -> compareBy<MediaEntry> { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.id }
            FileSortOption.DATE_DESC,
            FileSortOption.FILENAME_MIXED -> compareByDescending<MediaEntry> { it.dateModified }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenByDescending { it.id }
            FileSortOption.DATE_ASC -> compareBy<MediaEntry> { it.dateModified }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.id }
            FileSortOption.SIZE_DESC -> compareByDescending<MediaEntry> { it.size }
                .thenByDescending { it.dateModified }
                .thenBy { it.name.lowercase(Locale.ROOT) }
            FileSortOption.TYPE -> compareBy<MediaEntry> { it.extension.lowercase(Locale.ROOT) }
                .thenBy { it.name.lowercase(Locale.ROOT) }
                .thenBy { it.id }
        }
        return entries.sortedWith(comparator)
    }

    /**
     * Sorts directory entries ([FileItem]) with folders always grouped before files.
     * - [FileSortOption.NAME_ASC]: folders A–Z, then files A–Z.
     * - [FileSortOption.DATE_DESC]: folders modified DESC, then files modified DESC.
     * - [FileSortOption.DATE_ASC]: folders modified ASC, then files modified ASC.
     * - [FileSortOption.FILENAME_MIXED] (`↓filename`): folders A–Z independently, then files modified DESC.
     */
    fun sortFileItems(
        items: List<FileItem>,
        sortOption: FileSortOption
    ): List<FileItem> {
        if (items.size <= 1) return items
        val comparator = when (sortOption) {
            FileSortOption.NAME_ASC -> compareBy<FileItem>(
                { !it.isDirectory },
                { it.name.lowercase(Locale.ROOT) },
                { it.path.lowercase(Locale.ROOT) }
            )
            FileSortOption.DATE_DESC -> compareBy<FileItem>(
                { !it.isDirectory },
                { -it.lastModifiedMs },
                { it.name.lowercase(Locale.ROOT) },
                { it.path.lowercase(Locale.ROOT) }
            )
            FileSortOption.DATE_ASC -> compareBy<FileItem>(
                { !it.isDirectory },
                { it.lastModifiedMs },
                { it.name.lowercase(Locale.ROOT) },
                { it.path.lowercase(Locale.ROOT) }
            )
            FileSortOption.SIZE_DESC -> compareBy<FileItem>(
                { !it.isDirectory },
                { -it.sizeBytes },
                { it.name.lowercase(Locale.ROOT) },
                { it.path.lowercase(Locale.ROOT) }
            )
            FileSortOption.TYPE -> compareBy<FileItem>(
                { !it.isDirectory },
                { it.extension.lowercase(Locale.ROOT) },
                { it.name.lowercase(Locale.ROOT) },
                { it.path.lowercase(Locale.ROOT) }
            )
            FileSortOption.FILENAME_MIXED -> Comparator<FileItem> { a, b ->
                when {
                    a.isDirectory && !b.isDirectory -> -1
                    !a.isDirectory && b.isDirectory -> 1
                    a.isDirectory && b.isDirectory -> {
                        a.name.lowercase(Locale.ROOT).compareTo(b.name.lowercase(Locale.ROOT))
                            .takeIf { it != 0 }
                            ?: a.path.lowercase(Locale.ROOT).compareTo(b.path.lowercase(Locale.ROOT))
                    }
                    else -> {
                        b.lastModifiedMs.compareTo(a.lastModifiedMs).takeIf { it != 0 }
                            ?: a.name.lowercase(Locale.ROOT).compareTo(b.name.lowercase(Locale.ROOT))
                            .takeIf { it != 0 }
                            ?: a.path.lowercase(Locale.ROOT).compareTo(b.path.lowercase(Locale.ROOT))
                    }
                }
            }
        }
        return items.sortedWith(comparator)
    }
}
