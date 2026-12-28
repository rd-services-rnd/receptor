package app.receptor.broker.shared

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.net.Uri
import app.receptor.broker.BrokerLog
import receptor.core.shared.ExifTime
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException

internal data class DecodedPhoto(val bitmap: Bitmap, val originalWidth: Int, val originalHeight: Int)

internal sealed interface PhotoDecodeResult {
    data class Decoded(val photo: DecodedPhoto) : PhotoDecodeResult, AutoCloseable {
        override fun close() = photo.bitmap.recycle()
    }
    data object PermanentFailure : PhotoDecodeResult
    data object TemporaryFailure : PhotoDecodeResult
}

internal class PhotoImageLoader(private val resolver: ContentResolver) {
    suspend fun readTakenAtMs(
        uri: Uri,
        fallbackModifiedMs: Long?,
        zone: ZoneId,
        timeoutMs: Long = OPEN_TIMEOUT_MS,
    ): Long? {
        val result = openDocumentInTime(timeoutMs) { signal ->
            resolver.openAssetFileDescriptor(uri, "r", signal)?.use { asset ->
                asset.createInputStream().use { input ->
                    val exif = ExifInterface(input)
                    ExifTime.resolve(
                        exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL),
                        exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL),
                        null, zone,
                    ) ?: ExifTime.resolve(
                        exif.getAttribute(ExifInterface.TAG_DATETIME),
                        exif.getAttribute(ExifInterface.TAG_OFFSET_TIME),
                        fallbackModifiedMs, zone,
                    )
                }
            }
        }
        result?.onFailure { if (it is CancellationException) throw it }
        return result?.getOrNull() ?: fallbackModifiedMs?.takeIf { it > 0 }
    }

    suspend fun decodeBounded(uri: Uri, maxPx: Int, timeoutMs: Long = OPEN_TIMEOUT_MS): PhotoDecodeResult {
        val result = openDocumentInTime(timeoutMs) { signal ->
            val asset = resolver.openAssetFileDescriptor(uri, "r", signal) ?: return@openDocumentInTime temporaryFailure()
            var handedOff = false
            try {
                if (asset.length > MAX_INPUT_BYTES) {
                    BrokerLog.recordEvent("Photo exceeds the input limit")
                    return@openDocumentInTime PhotoDecodeResult.PermanentFailure
                }
                val source = ImageDecoder.createSource {
                    handedOff = true
                    asset
                }
                decodeBitmap(source, maxPx)
            } finally {
                if (!handedOff) asset.close()
            }
        } ?: return temporaryFailure("Photo decode timed out")
        return result.getOrElse { failure ->
            when (failure) {
                is CancellationException -> throw failure
                is IllegalArgumentException, is UnsupportedOperationException -> permanentFailure()
                is Exception -> temporaryFailure()
                else -> throw failure
            }
        } ?: temporaryFailure()
    }

    private fun permanentFailure(): PhotoDecodeResult {
        BrokerLog.recordEvent("Photo could not be decoded")
        return PhotoDecodeResult.PermanentFailure
    }

    private fun temporaryFailure(message: String = "Photo decode failed temporarily"): PhotoDecodeResult {
        BrokerLog.recordFailure(message)
        return PhotoDecodeResult.TemporaryFailure
    }

    private fun decodeBitmap(source: ImageDecoder.Source, maxPx: Int): PhotoDecodeResult = try {
        var width = 0
        var height = 0
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            width = info.size.width
            height = info.size.height
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = minOf(1.0, maxPx.toDouble() / maxOf(1, width, height))
            decoder.setTargetSize(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()))
        }
        PhotoDecodeResult.Decoded(DecodedPhoto(bitmap, width, height))
    } catch (failure: ImageDecoder.DecodeException) {
        if (classifyDecodeError(failure.error) == PhotoDecodeResult.TemporaryFailure) temporaryFailure() else permanentFailure()
    }

    companion object {
        const val LABEL_MAX_PX = 512
        const val TEXT_MAX_PX = 1600
        const val MAX_INPUT_BYTES = 64L * 1024 * 1024
        const val MIN_ANALYSIS_PX = 32

        fun classifyDecodeError(error: Int): PhotoDecodeResult =
            if (error == ImageDecoder.DecodeException.SOURCE_EXCEPTION) PhotoDecodeResult.TemporaryFailure
            else PhotoDecodeResult.PermanentFailure

        fun paddedSize(width: Int, height: Int): Pair<Int, Int> =
            maxOf(width, MIN_ANALYSIS_PX) to maxOf(height, MIN_ANALYSIS_PX)

        fun padToMinimum(bitmap: Bitmap): Bitmap {
            val (targetWidth, targetHeight) = paddedSize(bitmap.width, bitmap.height)
            if (targetWidth == bitmap.width && targetHeight == bitmap.height) return bitmap
            val padded = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
            Canvas(padded).apply {
                drawColor(Color.BLACK)
                drawBitmap(bitmap, 0f, 0f, null)
            }
            bitmap.recycle()
            return padded
        }
    }
}
