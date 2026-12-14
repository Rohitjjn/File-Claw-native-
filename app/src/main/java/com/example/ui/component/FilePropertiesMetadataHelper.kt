package com.example.ui.component

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.webkit.MimeTypeMap
import com.example.data.RecentFileEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FilePropertiesMetadata(
    val mimeType: String,
    val sizeBytes: Long,
    val sizeOnDiskBytes: Long?,
    val createdAtMs: Long?,
    val modifiedAtMs: Long?,
    val imageWidth: Int? = null,
    val imageHeight: Int? = null,
    val mediaDurationMs: Long? = null,
    val mediaResolution: String? = null,
    val mediaCodec: String? = null,
    val mediaBitrateKbps: Int? = null,
    val audioSampleRateHz: Int? = null,
    val apkPackageName: String? = null,
    val apkVersionName: String? = null,
    val apkVersionCode: Long? = null
)

data class FileHashDigests(
    val md5: String,
    val sha256: String
)

object FilePropertiesMetadataHelper {

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v", "flv")
    private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "m4b", "3ga", "amr")

    fun computeSizeOnDisk(logicalBytes: Long, blockSizeBytes: Long = 4096L): Long {
        if (logicalBytes <= 0L) return 0L
        val safeBlock = blockSizeBytes.coerceAtLeast(512L)
        return ((logicalBytes + safeBlock - 1L) / safeBlock) * safeBlock
    }

    fun formatExactByteSize(bytes: Long): String {
        val safeBytes = bytes.coerceAtLeast(0L)
        val nf = NumberFormat.getIntegerInstance()
        return "${formatFileSize(safeBytes)} (${nf.format(safeBytes)} bytes)"
    }

    fun formatDetailedTimestamp(timestampMs: Long?): String {
        if (timestampMs == null || timestampMs <= 0L) return "Unavailable"
        val sdf = SimpleDateFormat("MMM d, yyyy · h:mm:ss a", Locale.getDefault())
        return sdf.format(Date(timestampMs))
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun resolveMimeType(fileName: String, extension: String, contentResolverType: String? = null): String {
        if (!contentResolverType.isNullOrBlank()) return contentResolverType
        val ext = extension.ifBlank { fileName.substringAfterLast('.', "") }
            .lowercase(Locale.US)
            .trim()
        if (ext.isNotEmpty()) {
            MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(ext)?.let { return it }
        }
        return when (ext) {
            "md", "markdown" -> "text/markdown"
            "json" -> "application/json"
            "apk" -> "application/vnd.android.package-archive"
            "7z" -> "application/x-7z-compressed"
            "mkv" -> "video/x-matroska"
            else -> "application/octet-stream"
        }
    }

    suspend fun computeDigests(file: File): FileHashDigests? = withContext(Dispatchers.IO) {
        if (!file.exists() || !file.isFile) return@withContext null
        runCatching {
            val md5Digest = MessageDigest.getInstance("MD5")
            val sha256Digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    md5Digest.update(buffer, 0, read)
                    sha256Digest.update(buffer, 0, read)
                }
            }
            FileHashDigests(
                md5 = md5Digest.digest().toHexString(),
                sha256 = sha256Digest.digest().toHexString()
            )
        }.getOrNull()
    }

    suspend fun loadMetadata(context: Context, fileEntity: RecentFileEntity): FilePropertiesMetadata =
        withContext(Dispatchers.IO) {
            val file = File(fileEntity.path)
            val ext = fileEntity.extension.ifBlank { file.extension }.lowercase(Locale.US)
            val existsFile = file.exists() && file.isFile
            val existsDir = file.exists() && file.isDirectory

            val resolverType = fileEntity.sourceUri?.takeIf { it.isNotBlank() }?.let { rawUri ->
                runCatching { context.contentResolver.getType(Uri.parse(rawUri)) }.getOrNull()
            }
            val mimeType = if (existsDir) {
                "inode/directory"
            } else {
                resolveMimeType(fileEntity.name, ext, resolverType)
            }

            val sizeBytes = if (existsFile) file.length().coerceAtLeast(0L) else fileEntity.size.coerceAtLeast(0L)
            val modifiedAtMs = when {
                file.exists() && file.lastModified() > 0L -> file.lastModified()
                fileEntity.lastOpened > 0L -> fileEntity.lastOpened
                else -> null
            }

            val createdAtMs = if (file.exists()) {
                runCatching {
                    val attrs = Files.readAttributes(file.toPath(), BasicFileAttributes::class.java)
                    attrs.creationTime()?.toMillis()?.takeIf { it > 0L }
                }.getOrNull()
            } else null

            val sizeOnDiskBytes = if (!existsDir && file.exists()) {
                runCatching {
                    val statPath = file.parentFile?.takeIf { it.exists() } ?: file
                    val stat = StatFs(statPath.absolutePath)
                    computeSizeOnDisk(sizeBytes, stat.blockSizeLong)
                }.getOrNull() ?: computeSizeOnDisk(sizeBytes)
            } else null

            var imgWidth: Int? = null
            var imgHeight: Int? = null
            if (existsFile && ext in IMAGE_EXTS) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, opts)
                    if (opts.outWidth > 0 && opts.outHeight > 0) {
                        imgWidth = opts.outWidth
                        imgHeight = opts.outHeight
                    }
                }
            }

            var durationMs: Long? = null
            var resolution: String? = null
            var codec: String? = null
            var bitrateKbps: Int? = null
            var sampleRateHz: Int? = null
            if (existsFile && (ext in VIDEO_EXTS || ext in AUDIO_EXTS)) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(file.absolutePath)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()?.takeIf { it > 0L }
                    val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                    val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                    if (w != null && h != null && w > 0 && h > 0) {
                        resolution = "$w × $h px"
                    }
                    bitrateKbps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                        ?.toIntOrNull()?.takeIf { it > 0 }?.let { it / 1000 }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        sampleRateHz = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                            ?.toIntOrNull()?.takeIf { it > 0 }
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { retriever.release() }
                }

                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(file.absolutePath)
                    val codecs = mutableListOf<String>()
                    for (i in 0 until extractor.trackCount) {
                        val format = extractor.getTrackFormat(i)
                        val trackMime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                        if (trackMime.isNotBlank()) {
                            codecs.add(trackMime.substringAfter('/'))
                        }
                        if (sampleRateHz == null && format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRateHz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).takeIf { it > 0 }
                        }
                    }
                    if (codecs.isNotEmpty()) {
                        codec = codecs.distinct().joinToString(" + ")
                    }
                } catch (_: Throwable) {
                } finally {
                    runCatching { extractor.release() }
                }
            }

            var apkPkg: String? = null
            var apkVerName: String? = null
            var apkVerCode: Long? = null
            if (existsFile && ext == "apk") {
                runCatching {
                    val pm = context.packageManager
                    val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageArchiveInfo(file.absolutePath, PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageArchiveInfo(file.absolutePath, 0)
                    }
                    if (pkgInfo != null) {
                        apkPkg = pkgInfo.packageName
                        apkVerName = pkgInfo.versionName
                        apkVerCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            pkgInfo.longVersionCode
                        } else {
                            @Suppress("DEPRECATION")
                            pkgInfo.versionCode.toLong()
                        }
                    }
                }
            }

            FilePropertiesMetadata(
                mimeType = mimeType,
                sizeBytes = sizeBytes,
                sizeOnDiskBytes = sizeOnDiskBytes,
                createdAtMs = createdAtMs,
                modifiedAtMs = modifiedAtMs,
                imageWidth = imgWidth,
                imageHeight = imgHeight,
                mediaDurationMs = durationMs,
                mediaResolution = resolution,
                mediaCodec = codec,
                mediaBitrateKbps = bitrateKbps,
                audioSampleRateHz = sampleRateHz,
                apkPackageName = apkPkg,
                apkVersionName = apkVerName,
                apkVersionCode = apkVerCode
            )
        }

    private fun ByteArray.toHexString(): String {
        val chars = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = digits[v ushr 4]
            chars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(chars)
    }
}
