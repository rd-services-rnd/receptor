package app.receptor.broker.shared

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.ContactSheetGrid
import receptor.core.shared.ContactSheetLayout
import receptor.core.shared.SheetCell
import receptor.core.shared.SheetRect
import java.io.ByteArrayOutputStream

internal class AndroidSheetSurface(
    private val grid: ContactSheetGrid,
    private val loader: PhotoImageLoader,
) : SheetSurface {
    private val bitmap = Bitmap.createBitmap(grid.widthPx, grid.heightPx, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap).apply { drawColor(0xFF141414.toInt()) }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint().apply {
        color = 0xFF444444.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textSize = grid.badgeFontSizePx.toFloat()
        color = 0xFFFFFFFF.toInt()
    }

    override suspend fun decodeAndDraw(cell: SheetCell, photo: AccessiblePhoto, timeoutMs: Long): Boolean {
        val result = loader.decodeBounded(Uri.parse(photo.uri), grid.cellPx, timeoutMs)
        if (result !is PhotoDecodeResult.Decoded) return false
        val thumbnail = result.photo.bitmap
        try {
            currentCoroutineContext().ensureActive()
            val fitted = ContactSheetLayout.fitInsideCell(thumbnail.width, thumbnail.height, cell.rect)
            fill.color = 0xFF202020.toInt()
            canvas.drawRect(cell.rect.toRect(), fill)
            canvas.drawBitmap(thumbnail, null, fitted.toRect(), image)
            drawBadge(cell)
            return true
        } finally {
            thumbnail.recycle()
        }
    }

    override fun drawEmpty(cell: SheetCell) {
        fill.color = 0xFF2B2B2B.toInt()
        val bounds = cell.rect.toRect()
        canvas.drawRect(bounds, fill)
        canvas.drawRect(bounds, border)
        drawBadge(cell)
    }

    private fun drawBadge(cell: SheetCell) {
        val label = cell.number.toString()
        val inset = text.textSize / 6
        val left = cell.rect.left + inset
        val top = cell.rect.top + inset
        val width = text.measureText(label) + 4 * inset
        val height = text.descent() - text.ascent() + inset
        val pill = RectF(left, top, left + width, top + height)
        fill.color = 0xD9000000.toInt()
        canvas.drawRoundRect(pill, height / 2, height / 2, fill)
        canvas.drawText(label, left + 2 * inset, top + inset / 2 - text.ascent(), text)
    }

    private fun SheetRect.toRect() = Rect(left, top, left + width, top + height)

    override fun encodeJpeg(): ByteArray = ByteArrayOutputStream().also {
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it))
    }.toByteArray()

    override fun close() = bitmap.recycle()

    private companion object {
        const val JPEG_QUALITY = 85
    }
}
