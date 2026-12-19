package com.example.core.audio

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import com.example.data.filemanager.TrashVaultPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Result of loading the parent-folder playlist queue for an opened audio file. */
data class FolderAudioQueue(
    val folderPath: String,
    val folderName: String,
    val tracks: List<AudioTrack>,
    val initialTrackId: String
)

/**
 * Loads parent-folder audio playlists using MediaStore first (`IS_MUSIC` + duration > 1000 ms),
 * falling back cleanly to a direct folder listing when a file is unindexed or non-music audio
 * (e.g., voice notes/FLAC in Downloads). Supports large folders (500+ tracks) by deferring
 * heavy `MediaMetadataRetriever` inspection until a track is opened or inspected.
 */
class AudioQueueRepository(private val context: Context) {

    suspend fun loadParentFolderQueue(targetPath: String): FolderAudioQueue = withContext(Dispatchers.IO) {
        val targetFile = File(targetPath)
        val parentDir = targetFile.parentFile
        val parentPath = parentDir?.absolutePath.orEmpty()
        val folderName = parentDir?.name?.takeIf { it.isNotBlank() } ?: "Audio"

        val mediaStoreTracks = if (parentPath.isNotEmpty()) {
            queryFolderViaMediaStore(parentPath)
        } else {
            emptyList()
        }

        val byPath = LinkedHashMap<String, AudioTrack>(mediaStoreTracks.size + 8)
        mediaStoreTracks.forEach { byPath[it.path] = it }

        // Ensure direct folder audio files (including unindexed FLAC/M4A/voice clips) appear seamlessly.
        if (parentDir != null && parentDir.exists() && parentDir.isDirectory) {
            val siblings = parentDir.listFiles().orEmpty()
                .filter { it.isFile && !it.name.startsWith(".") && AudioFilePolicy.isAudioExtension(it.name) }
                .filterNot { TrashVaultPolicy.isTrashPath(it.absolutePath) }
            for (file in siblings) {
                if (!byPath.containsKey(file.absolutePath)) {
                    byPath[file.absolutePath] = buildLightweightTrack(file)
                }
            }
        }

        // Always guarantee the requested target file is present even if listing failed.
        if (targetFile.exists() && !byPath.containsKey(targetFile.absolutePath)) {
            byPath[targetFile.absolutePath] = buildLightweightTrack(targetFile)
        }

        val sorted = byPath.values.sortedWith { a, b ->
            AudioFilePolicy.compareNatural(a.fileName, b.fileName)
        }

        val finalTracks = if (sorted.isEmpty()) {
            listOf(buildLightweightTrack(targetFile))
        } else {
            sorted
        }

        val initialId = finalTracks.firstOrNull { it.path == targetFile.absolutePath }?.id
            ?: finalTracks.first().id

        FolderAudioQueue(
            folderPath = parentPath,
            folderName = folderName,
            tracks = finalTracks,
            initialTrackId = initialId
        )
    }

    /**
     * Hydrates a single track's technical metadata (`title`, `artist`, `duration`,
     * `bitrate`, `sampleRate`, `format`) using `MediaMetadataRetriever` off main thread.
     */
    suspend fun enrichTrackMetadata(track: AudioTrack): AudioTrack = withContext(Dispatchers.IO) {
        val file = File(track.path)
        if (!file.exists() || !file.canRead()) return@withContext track
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(track.path)
            val retTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val retArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val retAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val retDuration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            val retBitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
            val retSampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
            val retMime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)

            val resolvedTitle = AudioFilePolicy.resolveDisplayTitle(
                mediaStoreTitle = track.title.takeUnless { it == AudioFilePolicy.cleanTitleFromFileName(track.fileName) },
                retrieverTitle = retTitle,
                fileName = track.fileName
            )
            val resolvedArtist = AudioFilePolicy.resolveDisplayArtist(
                mediaStoreArtist = track.artist.takeUnless { it == "Unknown Artist" },
                retrieverArtist = retArtist
            )
            val resolvedMime = retMime?.takeIf { it.isNotBlank() } ?: track.mimeType
            track.copy(
                title = resolvedTitle,
                artist = resolvedArtist,
                album = retAlbum?.trim().orEmpty().ifBlank { track.album },
                durationMs = retDuration?.takeIf { it > 0L } ?: track.durationMs,
                sizeBytes = file.length().takeIf { it > 0L } ?: track.sizeBytes,
                lastModifiedMs = file.lastModified().takeIf { it > 0L } ?: track.lastModifiedMs,
                bitrateBps = retBitrate?.takeIf { it > 0L } ?: track.bitrateBps,
                sampleRateHz = retSampleRate?.takeIf { it > 0 } ?: track.sampleRateHz,
                mimeType = resolvedMime,
                formatLabel = AudioFilePolicy.formatLabelForExtension(track.extension, resolvedMime),
                metadataLoaded = true
            )
        } catch (_: Throwable) {
            track.copy(metadataLoaded = true)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun queryFolderViaMediaStore(parentPath: String): List<AudioTrack> {
        val result = ArrayList<AudioTrack>()
        val normalizedParent = if (parentPath.endsWith("/")) parentPath else "$parentPath/"
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.MIME_TYPE
        )
        val selection =
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 1000 AND ${MediaStore.Audio.Media.DATA} LIKE ?"
        val args = arrayOf("$normalizedParent%")

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val dataIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val modIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val mimeIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val path = cursor.getString(dataIdx) ?: continue
                    // Restrict strictly to the immediate parent folder (no nested subfolders).
                    val fileParent = File(path).parent ?: continue
                    if (fileParent != parentPath) continue
                    if (TrashVaultPolicy.isTrashPath(path)) continue

                    val mediaId = cursor.getLong(idIdx)
                    val fileName = cursor.getString(nameIdx)?.takeIf { it.isNotBlank() } ?: File(path).name
                    val msTitle = cursor.getString(titleIdx)
                    val msArtist = cursor.getString(artistIdx)
                    val msAlbum = cursor.getString(albumIdx).orEmpty()
                    val durationMs = cursor.getLong(durationIdx).coerceAtLeast(0L)
                    val sizeBytes = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    val modifiedSec = cursor.getLong(modIdx)
                    val mime = cursor.getString(mimeIdx)?.takeIf { it.isNotBlank() }
                        ?: AudioFilePolicy.mimeTypeForExtension(fileName.substringAfterLast('.', ""))
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        mediaId
                    ).toString()

                    result.add(
                        AudioTrack(
                            id = path,
                            path = path,
                            fileName = fileName,
                            title = AudioFilePolicy.resolveDisplayTitle(msTitle, null, fileName),
                            artist = AudioFilePolicy.resolveDisplayArtist(msArtist, null),
                            album = msAlbum,
                            durationMs = durationMs,
                            sizeBytes = sizeBytes,
                            lastModifiedMs = modifiedSec * 1000L,
                            contentUri = contentUri,
                            formatLabel = AudioFilePolicy.formatLabelForExtension(
                                fileName.substringAfterLast('.', ""),
                                mime
                            ),
                            mimeType = mime,
                            metadataLoaded = false
                        )
                    )
                }
            }
        }
        return result
    }

    private fun buildLightweightTrack(file: File): AudioTrack {
        val name = file.name.ifBlank { "Untitled" }
        val ext = name.substringAfterLast('.', "")
        val mime = AudioFilePolicy.mimeTypeForExtension(ext)
        return AudioTrack(
            id = file.absolutePath,
            path = file.absolutePath,
            fileName = name,
            title = AudioFilePolicy.cleanTitleFromFileName(name),
            artist = "Unknown Artist",
            durationMs = 0L,
            sizeBytes = if (file.exists()) file.length() else 0L,
            lastModifiedMs = if (file.exists()) file.lastModified() else 0L,
            formatLabel = AudioFilePolicy.formatLabelForExtension(ext, mime),
            mimeType = mime,
            metadataLoaded = false
        )
    }
}
