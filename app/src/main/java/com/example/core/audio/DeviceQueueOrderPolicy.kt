package com.example.core.audio

import java.io.File

/**
 * Pure-Kotlin ordering policy for device-wide audio playback queues.
 *
 * Uses a **stable device-wide order** matching the Audio category screen
 * (`lastModifiedMs` descending, tie-broken by natural file name ascending,
 * then path ascending). Tapping a track never reorders the list — callers
 * select the tapped track's index in the returned list as `initialIndex`.
 *
 * Excludes trash paths, deduplicates by absolute path, and guarantees the
 * tapped track is present even if MediaStore had not indexed it yet.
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

        return all.sortedWith { a, b ->
            val modCmp = b.lastModifiedMs.compareTo(a.lastModifiedMs)
            if (modCmp != 0) return@sortedWith modCmp
            val nameCmp = AudioFilePolicy.compareNatural(a.fileName, b.fileName)
            if (nameCmp != 0) return@sortedWith nameCmp
            a.path.compareTo(b.path, ignoreCase = true)
        }
    }

    fun folderDisplayName(parentPath: String): String {
        val name = File(parentPath).name
        return name.ifBlank { parentPath.ifBlank { "Audio" } }
    }
}
