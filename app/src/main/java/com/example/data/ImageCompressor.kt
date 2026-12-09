package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

data class AttachedImage(
    val base64: String,
    val thumbnail: ImageBitmap,
    val sizeKb: Int
)

object ImageCompressor {
    private const val MAX_DIMENSION_PX = 896
    private const val THUMBNAIL_PX = 96
    private const val JPEG_QUALITY = 75

    suspend fun compressFromUri(context: Context, uri: Uri): AttachedImage? =
        withContext(Dispatchers.IO) {
            try {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                val rawWidth = bounds.outWidth
                val rawHeight = bounds.outHeight
                if (rawWidth <= 0 || rawHeight <= 0) return@withContext null

                var sampleSize = 1
                while (max(rawWidth, rawHeight) / sampleSize > MAX_DIMENSION_PX * 2) {
                    sampleSize *= 2
                }

                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                val decoded = resolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                } ?: return@withContext null

                val maxSide = max(decoded.width, decoded.height)
                val scaled = if (maxSide > MAX_DIMENSION_PX) {
                    val ratio = MAX_DIMENSION_PX.toFloat() / maxSide.toFloat()
                    val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                    val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(decoded, targetW, targetH, true).also {
                        if (it !== decoded) decoded.recycle()
                    }
                } else {
                    decoded
                }

                val bytes = ByteArrayOutputStream().use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    out.toByteArray()
                }

                val thumbRatio = THUMBNAIL_PX.toFloat() / max(scaled.width, scaled.height).toFloat()
                val thumbW = (scaled.width * thumbRatio).toInt().coerceAtLeast(1)
                val thumbH = (scaled.height * thumbRatio).toInt().coerceAtLeast(1)
                val thumbBitmap = Bitmap.createScaledBitmap(scaled, thumbW, thumbH, true)
                if (thumbBitmap !== scaled) {
                    scaled.recycle()
                }

                val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                AttachedImage(
                    base64 = base64,
                    thumbnail = thumbBitmap.asImageBitmap(),
                    sizeKb = (bytes.size / 1024).coerceAtLeast(1)
                )
            } catch (_: Exception) {
                null
            }
        }
}
