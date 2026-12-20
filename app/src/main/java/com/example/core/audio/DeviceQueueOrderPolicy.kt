package com.example.core.audio

import java.io.File
import java.util.Locale

/**
 * Pure-Kotlin ordering policy for device-wide audio playback queues.
 *
 * Smart order:
 * 1. Tapped track first.
 * 2. Remaining tracks from its immediate parent folder in natural file order.
 * 3. Remaining device tracks grouped by folder name A→Z (case-insensitive),
 *    natural file order within each folder.
 *
 * Excludes trash paths, deduplicates by absolute path, and guarantees the tapped
 * track is present even if MediaStore had not indexed it yet.
 */
object DeviceQueueOrderPolicy {

    fun sort(
        candidates: List<AudioTrack>,
        targetPath: String,
        targetFallback: AudioTrack? = null,
        isTrashPath: (String) -> Boolean = { false }
    ): List<AudioTrack> {
        val normalizedTarget = targetPath.trim()
        val deduped = LinkedHashMap<String, AudioTrack>(candidates.size + 1)

        for (track in candidates) {
            val path = track.path
            if (path.isBlank() || isTrashPath(path)) continue
            if (!deduped.containsKey(path)) {
                deduped[path] = track
            }
        }

        if (normalizedTarget.isNotEmpty() && !deduped.containsKey(normalizedTarget) && !isTrashPath(normalizedTarget)) {
            val fallback = targetFallback ?: AudioTrack(
                id = normalizedTarget,
                path = normalizedTarget,
                fileName = File(normalizedTarget).name.ifBlank { "Untitled" },
                title = AudioFilePolicy.cleanTitleFromFileName(File(normalizedTarget).name),
                artist = "Unknown Artist"
            )
            deduped[normalizedTarget] = fallback
        }

        val all = deduped.values.toList()
        if (all.isEmpty()) return emptyList()

        val targetTrack = all.firstOrNull { it.path == normalizedTarget }
        val targetParent = if (normalizedTarget.isNotEmpty()) {
            File(normalizedTarget).parent.orEmpty()
        } else {
            targetTrack?.parentFolder.orEmpty()
        }

        val sameFolderRest = ArrayList<AudioTrack>()
        val otherFolders = LinkedHashMap<String, MutableList<AudioTrack>>()

        for (track in all) {
            if (targetTrack != null && track.path == targetTrack.path) continue
            val parent = track.parentFolder
            if (targetParent.isNotEmpty() && parent == targetParent) {
                sameFolderRest.add(track)
            } else {
                otherFolders.getOrPut(parent) { ArrayList() }.add(track)
            }
        }

        sameFolderRest.sortWith { a, b ->
            AudioFilePolicy.compareNatural(a.fileName, b.fileName)
        }

        val sortedOtherFolderKeys = otherFolders.keys.sortedWith { pathA, pathB ->
            val nameA = folderDisplayName(pathA).lowercase(Locale.ROOT)
            val nameB = folderDisplayName(pathB).lowercase(Locale.ROOT)
            val nameCmp = AudioFilePolicy.compareNatural(nameA, nameB)
            if (nameCmp != 0) nameCmp else pathA.compareTo(pathB, ignoreCase = true)
        }

        val ordered = ArrayList<AudioTrack>(all.size)
        if (targetTrack != null) {
            ordered.add(targetTrack)
        }
        ordered.addAll(sameFolderRest)
        for (key in sortedOtherFolderKeys) {
            val list = otherFolders[key] ?: continue
            list.sortWith { a, b -> AudioFilePolicy.compareNatural(a.fileName, b.fileName) }
            ordered.addAll(list)
        }
        return ordered
    }

    fun folderDisplayName(parentPath: String): String {
        val name = File(parentPath).name
        return name.ifBlank { parentPath.ifBlank { "Audio" } }
    }
}
