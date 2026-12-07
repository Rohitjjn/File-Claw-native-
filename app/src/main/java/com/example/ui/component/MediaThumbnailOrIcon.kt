package com.example.ui.component

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

enum class MediaThumbKind {
    NONE,
    IMAGE,
    VIDEO,
    AUDIO
}

object MediaThumbnailClassifier {
    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "avif")
    private val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "m4v", "flv")
    private val AUDIO_EXTS = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav", "wma", "m4b", "3ga", "amr")

    fun classify(extension: String): MediaThumbKind {
        val ext = extension.lowercase().trim().removePrefix(".")
        return when {
            ext in IMAGE_EXTS -> MediaThumbKind.IMAGE
            ext in VIDEO_EXTS -> MediaThumbKind.VIDEO
            ext in AUDIO_EXTS -> MediaThumbKind.AUDIO
            else -> MediaThumbKind.NONE
        }
    }
}

private object MediaThumbnailCache {
    // Byte-bounded caches (in KiB) to stay safe on low-RAM devices even with 4K video sources.
    private const val STANDARD_CACHE_KB = 8 * 1024
    private const val LOW_RAM_CACHE_KB = 3 * 1024
    private const val MAX_THUMB_DIM_PX = 240

    private fun createBitmapCache(maxKb: Int): LruCache<String, Bitmap> {
        return object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.allocationByteCount / 1024).coerceAtLeast(1)
            }
        }
    }

    @Volatile
    private var initializedLowRam: Boolean = false
    private val videoCache by lazy {
        createBitmapCache(if (initializedLowRam) LOW_RAM_CACHE_KB else STANDARD_CACHE_KB)
    }
    private val audioCache by lazy {
        createBitmapCache(if (initializedLowRam) LOW_RAM_CACHE_KB else STANDARD_CACHE_KB)
    }
    private val missingVideoKeys = LruCache<String, Boolean>(256)
    private val missingAudioKeys = LruCache<String, Boolean>(256)

    private fun configureRamProfile(context: Context) {
        if (!initializedLowRam) {
            val am = context.applicationContext.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am?.isLowRamDevice == true || (am?.memoryClass ?: 256) <= 192) {
                initializedLowRam = true
            }
        }
    }

    suspend fun loadVideoThumbnail(context: Context, path: String, contentUri: String?): Bitmap? {
        configureRamProfile(context)
        val key = contentUri?.takeIf { it.isNotBlank() } ?: path
        if (key.isBlank()) return null
        videoCache.get(key)?.let { return it }
        if (missingVideoKeys.get(key) == true) return null

        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                val file = if (path.isNotBlank()) File(path) else null
                val raw = when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !contentUri.isNullOrBlank() -> {
                        context.contentResolver.loadThumbnail(Uri.parse(contentUri), Size(MAX_THUMB_DIM_PX, MAX_THUMB_DIM_PX), null)
                    }
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && file != null && file.exists() -> {
                        ThumbnailUtils.createVideoThumbnail(file, Size(MAX_THUMB_DIM_PX, MAX_THUMB_DIM_PX), null)
                    }
                    else -> {
                        val retriever = MediaMetadataRetriever()
                        try {
                            if (!contentUri.isNullOrBlank()) {
                                retriever.setDataSource(context, Uri.parse(contentUri))
                            } else if (file != null && file.exists()) {
                                retriever.setDataSource(file.absolutePath)
                            } else {
                                return@runCatching null
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                retriever.getScaledFrameAtTime(
                                    1_000_000L,
                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    MAX_THUMB_DIM_PX,
                                    MAX_THUMB_DIM_PX
                                ) ?: retriever.getScaledFrameAtTime(
                                    0L,
                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    MAX_THUMB_DIM_PX,
                                    MAX_THUMB_DIM_PX
                                )
                            } else {
                                retriever.getFrameAtTime(1_000_000L) ?: retriever.getFrameAtTime(0L)
                            }
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }
                }
                downscaleAndRecycleIfNeeded(raw, MAX_THUMB_DIM_PX)
            }.getOrNull()
        }

        if (bmp != null) {
            videoCache.put(key, bmp)
        } else {
            missingVideoKeys.put(key, true)
        }
        return bmp
    }

    suspend fun loadAudioThumbnail(context: Context, path: String, contentUri: String?): Bitmap? {
        configureRamProfile(context)
        val key = contentUri?.takeIf { it.isNotBlank() } ?: path
        if (key.isBlank()) return null
        audioCache.get(key)?.let { return it }
        if (missingAudioKeys.get(key) == true) return null

        val bmp = withContext(Dispatchers.IO) {
            val file = if (path.isNotBlank()) File(path) else null
            val embedded = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    when {
                        file != null && file.exists() -> retriever.setDataSource(file.absolutePath)
                        !contentUri.isNullOrBlank() -> retriever.setDataSource(context, Uri.parse(contentUri))
                        else -> return@runCatching null
                    }
                    val artBytes = retriever.embeddedPicture ?: return@runCatching null
                    decodeBoundedBitmap(artBytes, targetSizePx = 220)
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()

            if (embedded != null) return@withContext embedded

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !contentUri.isNullOrBlank()) {
                return@withContext runCatching {
                    val raw = context.contentResolver.loadThumbnail(Uri.parse(contentUri), Size(220, 220), null)
                    downscaleAndRecycleIfNeeded(raw, 220)
                }.getOrNull()
            }
            null
        }

        if (bmp != null) {
            audioCache.put(key, bmp)
        } else {
            missingAudioKeys.put(key, true)
        }
        return bmp
    }

    private fun downscaleAndRecycleIfNeeded(bitmap: Bitmap?, maxDimPx: Int): Bitmap? {
        if (bitmap == null) return null
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim <= maxDimPx) return bitmap
        val ratio = maxDimPx.toFloat() / maxDim.toFloat()
        val dstW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
        val dstH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
        return runCatching {
            val scaled = Bitmap.createScaledBitmap(bitmap, dstW, dstH, true)
            if (scaled !== bitmap) bitmap.recycle()
            scaled
        }.getOrElse { bitmap }
    }

    private fun decodeBoundedBitmap(bytes: ByteArray, targetSizePx: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        var sampleSize = 1
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        if (maxDim > targetSizePx) {
            while (maxDim / (sampleSize * 2) >= targetSizePx) {
                sampleSize *= 2
            }
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
    }
}

/**
 * Displays the real thumbnail (image, video frame, or embedded audio album art) when available,
 * automatically falling back to [FileIcon] whenever a thumbnail does not exist or fails to load.
 */
@Composable
fun MediaThumbnailOrIcon(
    name: String,
    path: String,
    extension: String,
    modifier: Modifier = Modifier,
    sizeDp: Int = 40,
    cornerRadius: Dp = 10.dp,
    contentUri: String? = null,
    showVideoPlayBadge: Boolean = true
) {
    val resolvedExt = remember(name, extension) {
        extension.ifBlank { name.substringAfterLast('.', "") }.lowercase().trim()
    }
    val kind = remember(resolvedExt) { MediaThumbnailClassifier.classify(resolvedExt) }

    when (kind) {
        MediaThumbKind.IMAGE -> {
            val context = LocalContext.current
            val key = contentUri?.takeIf { it.isNotBlank() } ?: path
            var imageFailed by remember(key) { mutableStateOf(false) }
            val modelData = remember(path, contentUri) {
                when {
                    !contentUri.isNullOrBlank() -> Uri.parse(contentUri)
                    path.isNotBlank() && File(path).exists() -> File(path)
                    else -> null
                }
            }
            if (!imageFailed && modelData != null) {
                Box(
                    modifier = modifier
                        .size(sizeDp.dp)
                        .clip(RoundedCornerShape(cornerRadius))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(modelData)
                            .size(240)
                            .crossfade(true)
                            .build(),
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        onError = { imageFailed = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                FileIcon(extension = resolvedExt, size = sizeDp, modifier = modifier)
            }
        }

        MediaThumbKind.VIDEO -> {
            val context = LocalContext.current
            val key = contentUri?.takeIf { it.isNotBlank() } ?: path
            var bitmap by remember(key) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(key) {
                bitmap = MediaThumbnailCache.loadVideoThumbnail(context, path, contentUri)
            }
            val thumb = bitmap
            if (thumb != null) {
                Box(
                    modifier = modifier
                        .size(sizeDp.dp)
                        .clip(RoundedCornerShape(cornerRadius))
                        .background(Color(0xFF1F1D1B)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = thumb.asImageBitmap(),
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (showVideoPlayBadge) {
                        Box(
                            modifier = Modifier
                                .size((sizeDp * 0.42f).coerceIn(14f, 22f).dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size((sizeDp * 0.28f).coerceIn(10f, 15f).dp)
                            )
                        }
                    }
                }
            } else {
                FileIcon(extension = resolvedExt, size = sizeDp, modifier = modifier)
            }
        }

        MediaThumbKind.AUDIO -> {
            val context = LocalContext.current
            val key = contentUri?.takeIf { it.isNotBlank() } ?: path
            var bitmap by remember(key) { mutableStateOf<Bitmap?>(null) }
            LaunchedEffect(key) {
                bitmap = MediaThumbnailCache.loadAudioThumbnail(context, path, contentUri)
            }
            val albumArt = bitmap
            if (albumArt != null) {
                Box(
                    modifier = modifier
                        .size(sizeDp.dp)
                        .clip(RoundedCornerShape(cornerRadius))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = albumArt.asImageBitmap(),
                        contentDescription = name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            } else {
                FileIcon(extension = resolvedExt, size = sizeDp, modifier = modifier)
            }
        }

        MediaThumbKind.NONE -> {
            FileIcon(extension = resolvedExt, size = sizeDp, modifier = modifier)
        }
    }
}
