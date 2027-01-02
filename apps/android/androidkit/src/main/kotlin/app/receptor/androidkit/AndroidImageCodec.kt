package app.receptor.androidkit

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Rect
import receptor.shell.ImageCodec
import receptor.shell.RenderedImage
import java.io.ByteArrayOutputStream
import java.nio.channels.FileChannel

class AndroidImageCodec(private val recordFailure: (String) -> Unit) : ImageCodec {
    override fun render(channel: FileChannel, maxPx: Int, crop: IntArray?): RenderedImage? {
        val bytes = try {
            readImageBytes(channel::size, channel::read)
        } catch (e: Exception) {
            recordFailure("Image reading failed")
            return null
        }
        if (bytes == null) {
            recordFailure("Image too large to decode")
            return null
        }
        return render(bytes, maxPx, crop)
    }

    fun render(bytes: java.nio.ByteBuffer, maxPx: Int, crop: IntArray?): RenderedImage? {
        var srcW = 0
        var srcH = 0
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes)) { decoder, info, _ ->
                srcW = info.size.width
                srcH = info.size.height
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                if (crop != null) {
                    val x = crop[0].coerceIn(0, srcW - 1); val y = crop[1].coerceIn(0, srcH - 1)
                    decoder.crop = Rect(x, y, (x + crop[2]).coerceAtMost(srcW), (y + crop[3]).coerceAtMost(srcH))
                } else {
                    val scale = minOf(1.0, maxPx.toDouble() / maxOf(srcW, srcH))
                    decoder.setTargetSize(maxOf(1, (srcW * scale).toInt()), maxOf(1, (srcH * scale).toInt()))
                }
            }
        } catch (e: Exception) {
            recordFailure("Image decoding failed")
            return null
        }
        val scaled = if (crop != null && maxOf(bitmap.width, bitmap.height) > maxPx) {
            val s = maxPx.toDouble() / maxOf(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * s).toInt()), maxOf(1, (bitmap.height * s).toInt()), true)
        } else bitmap
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        return RenderedImage(out.toByteArray(), JPEG_MIME_TYPE, scaled.width, scaled.height, srcW, srcH)
    }

    private companion object {
        const val JPEG_QUALITY = 85
        const val JPEG_MIME_TYPE = "image/jpeg"
    }
}
