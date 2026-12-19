package com.example.ui.component

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import coil.request.videoFrameOption
import com.example.BuildConfig
import com.example.ui.filemanager.MediaEntry
import com.example.utils.ApkIconModel
import com.example.utils.AudioAlbumArtModel
import java.io.File

enum class MediaThumbKind {
    NONE,
    IMAGE,
    VIDEO,
    AUDIO,
    APK
}

enum class ThumbnailAttemptStage {
    CONTENT_URI,
    FILE_PATH,
    EXHAUSTED
}

object ThumbnailFallbackPolicy {
    fun initialStage(contentUri: String?, path: String): ThumbnailAttemptStage = when {
        !contentUri.isNullOrBlank() -> ThumbnailAttemptStage.CONTENT_URI
        path.isNotBlank() -> ThumbnailAttemptStage.FILE_PATH
        else -> ThumbnailAttemptStage.EXHAUSTED
    }

    fun nextStageOnFailure(
        current: ThumbnailAttemptStage,
        path: String
    ): ThumbnailAttemptStage = when (current) {
        ThumbnailAttemptStage.CONTENT_URI ->
            if (path.isNotBlank()) ThumbnailAttemptStage.FILE_PATH else ThumbnailAttemptStage.EXHAUSTED
        ThumbnailAttemptStage.FILE_PATH,
        ThumbnailAttemptStage.EXHAUSTED -> ThumbnailAttemptStage.EXHAUSTED
    }

    fun buildStableKey(
        prefix: String,
        stage: ThumbnailAttemptStage,
        contentUri: String?,
        path: String,
        lastModifiedMs: Long,
        sizeBytes: Long = 0L
    ): String {
        val targetId = when (stage) {
            ThumbnailAttemptStage.CONTENT_URI -> contentUri?.takeIf { it.isNotBlank() } ?: path
            ThumbnailAttemptStage.FILE_PATH,
            ThumbnailAttemptStage.EXHAUSTED -> path
        }
        return "$prefix:${stage.name}:$targetId:$lastModifiedMs:$sizeBytes"
    }
}

object VideoThumbnailCachePolicy {
    const val THUMB_PIXEL_SIZE = 256
    const val VIDEO_FRAME_MILLIS = 0L
    const val VIDEO_PLACEHOLDER_ARGB = 0xFF1E293B.toInt()

    fun cacheKey(contentUri: String?, path: String, lastModifiedMs: Long): String {
        val stableId = contentUri?.takeIf { it.isNotBlank() } ?: path
        return "video_thumb:$stableId:$lastModifiedMs"
    }

    fun buildRequest(
        context: Context,
        modelData: Any,
        contentUri: String?,
        path: String,
        lastModifiedMs: Long,
        stableKeyOverride: String? = null
    ): ImageRequest {
        val stableKey = stableKeyOverride ?: cacheKey(contentUri, path, lastModifiedMs)
        return ImageRequest.Builder(context)
            .data(modelData)
            .size(THUMB_PIXEL_SIZE, THUMB_PIXEL_SIZE)
            .memoryCacheKey(stableKey)
            .diskCacheKey(stableKey)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .placeholder(android.graphics.drawable.ColorDrawable(VIDEO_PLACEHOLDER_ARGB))
            .videoFrameMillis(VIDEO_FRAME_MILLIS)
            .videoFrameOption(MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            .crossfade(120)
            .build()
    }

    fun prefetchVideos(
        context: Context,
        videos: List<MediaEntry>,
        maxCount: Int = 20
    ) {
        if (videos.isEmpty()) return
        val loader = Coil.imageLoader(context.applicationContext)
        videos.take(maxCount).forEach { entry ->
            val data: Any? = when {
                !entry.contentUri.isNullOrBlank() -> Uri.parse(entry.contentUri)
                entry.path.isNotBlank() -> File(entry.path)
                else -> null
            }
            if (data != null) {
                loader.enqueue(
                    buildRequest(
                        context = context.applicationContext,
                        modelData = data,
                        contentUri = entry.contentUri,
                        path = entry.path,
                        lastModifiedMs = entry.dateModified
                    )
                )
            }
        }
    }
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
            ext == "apk" -> MediaThumbKind.APK
            else -> MediaThumbKind.NONE
        }
    }
}

/**
 * Displays thumbnails (image, video frame, audio album art, or APK launcher icon) through the
 * single shared Coil [coil.ImageLoader] at ~256px with ordered `contentUri -> File(path)` fallback.
 * Falls back cleanly to [FileIcon] whenever all thumbnail stages fail to decode.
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
    showVideoPlayBadge: Boolean = true,
    lastModifiedMs: Long = 0L
) {
    val resolvedExt = remember(name, extension) {
        extension.ifBlank { name.substringAfterLast('.', "") }.lowercase().trim()
    }
    val kind = remember(resolvedExt) { MediaThumbnailClassifier.classify(resolvedExt) }

    if (kind == MediaThumbKind.NONE) {
        FileIcon(extension = resolvedExt, size = sizeDp, modifier = modifier)
        return
    }

    val context = LocalContext.current
    var attemptStage by remember(kind, contentUri, path, lastModifiedMs) {
        mutableStateOf(
            if (kind == MediaThumbKind.AUDIO || kind == MediaThumbKind.APK) {
                ThumbnailAttemptStage.FILE_PATH
            } else {
                ThumbnailFallbackPolicy.initialStage(contentUri, path)
            }
        )
    }

    val stableKey = remember(kind, attemptStage, contentUri, path, lastModifiedMs) {
        if (kind == MediaThumbKind.VIDEO) {
            ThumbnailFallbackPolicy.buildStableKey("video_thumb", attemptStage, contentUri, path, lastModifiedMs)
        } else {
            ThumbnailFallbackPolicy.buildStableKey("thumb_${kind.name}", attemptStage, contentUri, path, lastModifiedMs)
        }
    }

    val modelData: Any? = remember(kind, attemptStage, path, contentUri, lastModifiedMs) {
        when (kind) {
            MediaThumbKind.IMAGE, MediaThumbKind.VIDEO -> when (attemptStage) {
                ThumbnailAttemptStage.CONTENT_URI -> contentUri?.takeIf { it.isNotBlank() }?.let(Uri::parse)
                ThumbnailAttemptStage.FILE_PATH -> path.takeIf { it.isNotBlank() }?.let(::File)
                ThumbnailAttemptStage.EXHAUSTED -> null
            }
            MediaThumbKind.AUDIO -> {
                if (attemptStage != ThumbnailAttemptStage.EXHAUSTED && (path.isNotBlank() || !contentUri.isNullOrBlank())) {
                    AudioAlbumArtModel(
                        path = path,
                        contentUri = contentUri,
                        lastModifiedMs = lastModifiedMs
                    )
                } else {
                    null
                }
            }
            MediaThumbKind.APK -> {
                if (attemptStage != ThumbnailAttemptStage.EXHAUSTED && path.isNotBlank()) {
                    ApkIconModel(path = path, lastModifiedMs = lastModifiedMs)
                } else {
                    null
                }
            }
            MediaThumbKind.NONE -> null
        }
    }

    if (attemptStage == ThumbnailAttemptStage.EXHAUSTED || modelData == null) {
        FileIcon(extension = resolvedExt, size = sizeDp, modifier = modifier)
        return
    }

    val containerBg = when (kind) {
        MediaThumbKind.VIDEO -> Color(VideoThumbnailCachePolicy.VIDEO_PLACEHOLDER_ARGB)
        MediaThumbKind.APK -> Color.Transparent
        else -> MaterialTheme.colorScheme.surfaceVariant
    }

    Box(
        modifier = modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(cornerRadius))
            .background(containerBg),
        contentAlignment = Alignment.Center
    ) {
        val placeholderColorArgb = containerBg.toArgb()
        val request = remember(context, modelData, kind, stableKey, placeholderColorArgb, contentUri, path, lastModifiedMs) {
            if (kind == MediaThumbKind.VIDEO) {
                VideoThumbnailCachePolicy.buildRequest(
                    context = context,
                    modelData = modelData,
                    contentUri = contentUri,
                    path = path,
                    lastModifiedMs = lastModifiedMs,
                    stableKeyOverride = stableKey
                )
            } else {
                ImageRequest.Builder(context)
                    .data(modelData)
                    .size(256, 256)
                    .memoryCacheKey(stableKey)
                    .diskCacheKey(stableKey)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .placeholder(android.graphics.drawable.ColorDrawable(placeholderColorArgb))
                    .crossfade(120)
                    .build()
            }
        }

        AsyncImage(
            model = request,
            contentDescription = name,
            contentScale = if (kind == MediaThumbKind.APK) ContentScale.Fit else ContentScale.Crop,
            onSuccess = { result ->
                if (BuildConfig.DEBUG) {
                    Log.d("THUMB_DEBUG", "success kind=$kind stage=$attemptStage name=$name src=${result.result.dataSource}")
                }
            },
            onError = { err ->
                val next = if (kind == MediaThumbKind.IMAGE || kind == MediaThumbKind.VIDEO) {
                    ThumbnailFallbackPolicy.nextStageOnFailure(attemptStage, path)
                } else {
                    ThumbnailAttemptStage.EXHAUSTED
                }
                if (BuildConfig.DEBUG) {
                    Log.d(
                        "THUMB_DEBUG",
                        "error kind=$kind stage=$attemptStage next=$next name=$name msg=${err.result.throwable.message}"
                    )
                }
                attemptStage = next
            },
            modifier = Modifier.fillMaxSize()
        )

        if (kind == MediaThumbKind.VIDEO && showVideoPlayBadge) {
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
}

/**
 * Shared photo/album-cover loader using ordered `contentUri -> File(path)` fallback with
 * bounded decode size and [BuildConfig.DEBUG] `THUMB_DEBUG` logging.
 */
@Composable
fun FallbackPhotoAsyncImage(
    contentUri: String?,
    filePath: String,
    contentDescription: String,
    cacheKeyPrefix: String,
    targetSizePx: Int,
    modifier: Modifier = Modifier,
    lastModifiedMs: Long = 0L,
    placeholderArgb: Int? = null,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    var stage by remember(cacheKeyPrefix, contentUri, filePath, lastModifiedMs) {
        mutableStateOf(ThumbnailFallbackPolicy.initialStage(contentUri, filePath))
    }
    if (stage == ThumbnailAttemptStage.EXHAUSTED) return

    val stableKey = remember(cacheKeyPrefix, stage, contentUri, filePath, lastModifiedMs) {
        ThumbnailFallbackPolicy.buildStableKey(
            prefix = cacheKeyPrefix,
            stage = stage,
            contentUri = contentUri,
            path = filePath,
            lastModifiedMs = lastModifiedMs
        )
    }
    val data: Any = when (stage) {
        ThumbnailAttemptStage.CONTENT_URI -> contentUri?.takeIf { it.isNotBlank() }?.let(Uri::parse) ?: File(filePath)
        ThumbnailAttemptStage.FILE_PATH -> File(filePath)
        ThumbnailAttemptStage.EXHAUSTED -> return
    }
    val request = remember(context, stage, stableKey, targetSizePx, placeholderArgb) {
        ImageRequest.Builder(context)
            .data(data)
            .size(targetSizePx, targetSizePx)
            .memoryCacheKey(stableKey)
            .diskCacheKey(stableKey)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .apply {
                if (placeholderArgb != null) {
                    placeholder(android.graphics.drawable.ColorDrawable(placeholderArgb))
                }
            }
            .crossfade(120)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = contentScale,
        onError = { err ->
            val next = ThumbnailFallbackPolicy.nextStageOnFailure(stage, filePath)
            if (BuildConfig.DEBUG) {
                Log.d(
                    "THUMB_DEBUG",
                    "photo/album error prefix=$cacheKeyPrefix stage=$stage next=$next desc=$contentDescription msg=${err.result.throwable.message}"
                )
            }
            stage = next
        },
        modifier = modifier
    )
}
