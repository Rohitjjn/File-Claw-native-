package com.example.core.video

import java.io.File

/**
 * Pure-Kotlin stable device-wide ordering policy for video playlists matching
 * the Videos category screen (`lastModifiedMs` descending, tie-broken by natural
 * file name ascending, then path ascending). Tapping any video never reorders
 * the list; callers select its index as `initialIndex`.
 */
object VideoDeviceQueueOrderPolicy {

    fun sort(
        candidates: List<VideoQueueItem>,
        targetPath: String,
        targetFallback: VideoQueueItem? = null,
        isTrashPath: (String) -> Boolean = { false },
        isHiddenPath: (String) -> Boolean = { false }
    ): List<VideoQueueItem> {
        val normalizedTarget = targetPath.trim()
        val deduped = LinkedHashMap<String, VideoQueueItem>(candidates.size + 1)

        for (item in candidates) {
            val path = item.path
            if (path.isBlank() || isTrashPath(path) || isHiddenPath(path)) continue
            if (!deduped.containsKey(path)) {
                deduped[path] = item
            }
        }

        if (normalizedTarget.isNotEmpty() &&
            !deduped.containsKey(normalizedTarget) &&
            !isTrashPath(normalizedTarget) &&
            !isHiddenPath(normalizedTarget)
        ) {
            val file = File(normalizedTarget)
            val fallback = targetFallback ?: VideoQueueItem(
                id = normalizedTarget,
                path = normalizedTarget,
                fileName = file.name.ifBlank { "Video" },
                title = file.nameWithoutExtension.ifBlank { file.name.ifBlank { "Video" } },
                folderName = file.parentFile?.name?.takeIf { it.isNotBlank() } ?: "Videos",
                sizeBytes = 0L,
                lastModifiedMs = 0L
            )
            deduped[normalizedTarget] = fallback
        }

        val all = deduped.values.toList()
        if (all.isEmpty()) return emptyList()

        return all.sortedWith { a, b ->
            val modCmp = b.lastModifiedMs.compareTo(a.lastModifiedMs)
            if (modCmp != 0) return@sortedWith modCmp
            val nameCmp = compareNatural(a.fileName, b.fileName)
            if (nameCmp != 0) return@sortedWith nameCmp
            a.path.compareTo(b.path, ignoreCase = true)
        }
    }

    internal fun compareNatural(a: String, b: String): Int {
        var i = 0
        var j = 0
        val la = a.length
        val lb = b.length
        while (i < la && j < lb) {
            val ca = a[i]
            val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                val startA = i
                while (i < la && a[i].isDigit()) i++
                val startB = j
                while (j < lb && b[j].isDigit()) j++
                val numA = a.substring(startA, i).trimStart('0').ifEmpty { "0" }
                val numB = b.substring(startB, j).trimStart('0').ifEmpty { "0" }
                if (numA.length != numB.length) return numA.length.compareTo(numB.length)
                val cmp = numA.compareTo(numB)
                if (cmp != 0) return cmp
            } else {
                val cmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (cmp != 0) return cmp
                i++
                j++
            }
        }
        return la.compareTo(lb)
    }
}
