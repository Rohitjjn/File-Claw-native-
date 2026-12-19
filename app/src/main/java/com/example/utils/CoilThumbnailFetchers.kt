package com.example.utils

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import com.example.BuildConfig

data class AudioAlbumArtModel(
    val path: String,
    val contentUri: String? = null,
    val lastModifiedMs: Long = 0L
)

data class ApkIconModel(
    val path: String,
    val lastModifiedMs: Long = 0L,
    val packageName: String = ""
)

class AudioAlbumArtKeyer : Keyer<AudioAlbumArtModel> {
    override fun key(data: AudioAlbumArtModel, options: Options): String {
        val base = data.contentUri?.takeIf { it.isNotBlank() } ?: data.path
        return "audio_art:$base:${data.lastModifiedMs}"
    }
}

class ApkIconKeyer : Keyer<ApkIconModel> {
    override fun key(data: ApkIconModel, options: Options): String {
        return "apk_icon:${data.path}:${data.packageName}:${data.lastModifiedMs}"
    }
}

class AudioAlbumArtFetcher(
    private val context: Context,
    private val model: AudioAlbumArtModel
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val bitmap = decodeBoundedAudioArt()
            ?: run {
                if (BuildConfig.DEBUG) {
                    Log.d("THUMB_DEBUG", "audio art miss path=${model.path} uri=${model.contentUri}")
                }
                throw IllegalStateException("No embedded audio art for ${model.path}")
            }
        return DrawableResult(
            drawable = BitmapDrawable(context.resources, bitmap),
            isSampled = true,
            dataSource = DataSource.DISK
        )
    }

    private fun decodeBoundedAudioArt(): Bitmap? {
        if (model.path.isNotBlank()) {
            val fromPath = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(model.path)
                    retriever.embeddedPicture?.let { decodeBoundedBitmap(it, MAX_THUMB_DIM_PX) }
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
            if (fromPath != null) return fromPath
        }

        if (!model.contentUri.isNullOrBlank()) {
            val fromUri = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, Uri.parse(model.contentUri))
                    retriever.embeddedPicture?.let { decodeBoundedBitmap(it, MAX_THUMB_DIM_PX) }
                } finally {
                    runCatching { retriever.release() }
                }
            }.getOrNull()
            if (fromUri != null) return fromUri
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !model.contentUri.isNullOrBlank()) {
            return runCatching {
                val raw = context.contentResolver.loadThumbnail(
                    Uri.parse(model.contentUri),
                    Size(MAX_THUMB_DIM_PX, MAX_THUMB_DIM_PX),
                    null
                )
                downscaleIfNeeded(raw, MAX_THUMB_DIM_PX)
            }.getOrNull()
        }
        return null
    }

    class Factory(private val context: Context) : Fetcher.Factory<AudioAlbumArtModel> {
        override fun create(data: AudioAlbumArtModel, options: Options, imageLoader: ImageLoader): Fetcher {
            return AudioAlbumArtFetcher(context, data)
        }
    }

    companion object {
        const val MAX_THUMB_DIM_PX = 240

        internal fun decodeBoundedBitmap(bytes: ByteArray, targetSizePx: Int): Bitmap? {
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

        internal fun downscaleIfNeeded(bitmap: Bitmap?, maxDimPx: Int): Bitmap? {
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
    }
}

class ApkIconFetcher(
    private val context: Context,
    private val model: ApkIconModel
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val pm = context.packageManager
        val iconDrawable: Drawable = run {
            val pkgInfo = if (model.path.isNotBlank()) {
                runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.getPackageArchiveInfo(model.path, PackageManager.PackageInfoFlags.of(0L))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.getPackageArchiveInfo(model.path, 0)
                    }
                }.getOrNull()
            } else null

            val archiveDrawable = pkgInfo?.applicationInfo?.let { appInfo ->
                appInfo.sourceDir = model.path
                appInfo.publicSourceDir = model.path
                runCatching { appInfo.loadIcon(pm) }.getOrNull()
            }
            archiveDrawable ?: if (model.packageName.isNotBlank()) {
                runCatching { pm.getApplicationIcon(model.packageName) }.getOrNull()
            } else {
                null
            } ?: throw IllegalStateException("No APK icon available")
        }

        val boundedBitmap = drawableToBoundedBitmap(iconDrawable, AudioAlbumArtFetcher.MAX_THUMB_DIM_PX)
        return DrawableResult(
            drawable = BitmapDrawable(context.resources, boundedBitmap),
            isSampled = true,
            dataSource = DataSource.DISK
        )
    }

    private fun drawableToBoundedBitmap(drawable: Drawable, maxDimPx: Int): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return AudioAlbumArtFetcher.downscaleIfNeeded(
                drawable.bitmap.copy(Bitmap.Config.ARGB_8888, false),
                maxDimPx
            ) ?: drawable.bitmap
        }
        val rawW = drawable.intrinsicWidth.takeIf { it > 0 } ?: 144
        val rawH = drawable.intrinsicHeight.takeIf { it > 0 } ?: 144
        val scale = if (maxOf(rawW, rawH) > maxDimPx) maxDimPx.toFloat() / maxOf(rawW, rawH).toFloat() else 1f
        val w = (rawW * scale).toInt().coerceIn(48, maxDimPx)
        val h = (rawH * scale).toInt().coerceIn(48, maxDimPx)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        return bitmap
    }

    class Factory(private val context: Context) : Fetcher.Factory<ApkIconModel> {
        override fun create(data: ApkIconModel, options: Options, imageLoader: ImageLoader): Fetcher {
            return ApkIconFetcher(context, data)
        }
    }
}
