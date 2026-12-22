package com.example.core.audio

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.provider.MediaStore
import com.example.data.filemanager.TrashVaultPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Result of loading an audio playlist queue (device-wide library or single folder). */
data class FolderAudioQueue(
    val folderPath: String,
    val folderName: String,
    val tracks: List<AudioTrack>,
    val initialTrackId: String,
    val libraryMode: Boolean = false
)

/**
 * Loads audio playback queues from MediaStore (`IS_MUSIC != 0 AND DURATION > 1000`).
 *
 * Round 21 uses a single device-wide query ([loadDeviceLibraryQueue]) ordered by
 * [DeviceQueueOrderPolicy]: tapped track first, rest of its parent folder in natural
 * order, then all remaining device audio grouped by folder name A→Z.
 */
class AudioQueueRepository(private val context: Context) {

    /**
     * Queries the entire device audio library once (no folder filter, no retriever calls)
     * and orders tracks via [DeviceQueueOrderPolicy.sort].
     */
    suspend fun loadDeviceLibraryQueue(targetPath: String): FolderAudioQueue = withContext(Dispatchers.IO) {
        val targetFile = File(targetPath)
        val parentDir = targetFile.parentFile
        val parentPath = parentDir?.absolutePath.orEmpty()
        val folderName = parentDir?.name?.takeIf { it.isNotBlank() } ?: "Audio"

        val candidates = ArrayList<AudioTrack>(queryDeviceAudioViaMediaStore())

        // Include sibling unindexed audio files in the tapped folder (e.g., FLAC/voice notes).
        if (parentDir != null && parentDir.exists() && parentDir.isDirectory) {
            val siblings = parentDir.listFiles().orEmpty()
                .filter { it.isFile && !it.name.startsWith(".") && AudioFilePolicy.isAudioExtension(it.name) }
                .filterNot { TrashVaultPolicy.isTrashPath(it.absolutePath) }
            siblings.forEach { file ->
                candidates.add(buildLightweightTrack(file))
            }
        }

        val fallbackTrack = buildLightweightTrack(targetFile)

        val ordered = DeviceQueueOrderPolicy.sort(
            candidates = candidates,
            targetPath = targetFile.absolutePath,
            targetFallback = fallbackTrack,
            isTrashPath = { TrashVaultPolicy.isTrashPath(it) }
        )

        val finalTracks = ordered.ifEmpty { listOf(fallbackTrack) }
        val initialId = finalTracks.firstOrNull { it.path == targetFile.absolutePath }?.id
            ?: finalTracks.first().id

        FolderAudioQueue(
            folderPath = parentPath,
            folderName = folderName,
            tracks = finalTracks,
            initialTrackId = initialId,
            libraryMode = true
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

    private fun queryDeviceAudioViaMediaStore(): List<AudioTrack> {
        val result = ArrayList<AudioTrack>()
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
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} > 1000"

        val sortOrder =
            "${MediaStore.Audio.Media.DATE_MODIFIED} DESC, ${MediaStore.Audio.Media.DATE_ADDED} DESC, ${MediaStore.Audio.Media._ID} DESC"

        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                sortOrder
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
