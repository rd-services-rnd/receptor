package receptor.core.shared

import receptor.core.cli.UsageException
import java.io.File
import kotlin.math.roundToInt

data class SheetRect(val left: Int, val top: Int, val width: Int, val height: Int)
data class SheetCell(val number: Int, val rect: SheetRect)

data class ContactSheetGrid(
    val columns: Int,
    val rows: Int,
    val cellPx: Int,
    val gapPx: Int,
    val paddingPx: Int,
    val widthPx: Int,
    val heightPx: Int,
    val badgeFontSizePx: Int,
    val cells: List<SheetCell>,
)

data class PhotoSheetEntry(val number: Int, val id: String, val isMissing: Boolean = false)
data class PhotoSheetRequest(val connectionId: String, val photoIds: List<String>, val adaptiveColumns: Boolean)

data class PhotoSheetResult(
    val jpeg: ByteArray,
    val width: Int,
    val height: Int,
    val entries: List<PhotoSheetEntry>,
    val unopened: List<PhotoSheetEntry>,
    val timedOutCount: Int,
) {
    val drawnCount: Int get() = entries.count { !it.isMissing }
}

object ContactSheetLayout {
    const val MIN_SHEET_PHOTOS = 2
    const val MAX_SHEET_PHOTOS = 48
    const val DEFAULT_COLUMNS = 8
    const val MAX_SHEET_SIDE_PX = 3144
    const val MAX_CELL_PX = 1024
    const val GAP_PX = 8
    const val PADDING_PX = 8
    const val READABLE_PREVIEW_LONGEST_SIDE_PX = 1568

    fun chooseColumns(count: Int, adaptiveColumns: Boolean): Int {
        require(count in 1..MAX_SHEET_PHOTOS)
        if (!adaptiveColumns) return minOf(count, DEFAULT_COLUMNS)
        return when {
            count <= 2 -> count
            count <= 4 -> 2
            count <= 9 -> 3
            count <= 16 -> 4
            count <= 25 -> 5
            count <= 36 -> 6
            else -> DEFAULT_COLUMNS
        }
    }

    fun plan(count: Int, adaptiveColumns: Boolean = false): ContactSheetGrid {
        val columns = chooseColumns(count, adaptiveColumns)
        val rows = (count + columns - 1) / columns
        val longestCells = maxOf(columns, rows)
        fun spacing(cells: Int) = 2 * PADDING_PX + (cells - 1) * GAP_PX
        val available = MAX_SHEET_SIDE_PX - spacing(longestCells)
        val cellPx = (available / longestCells).coerceIn(1, MAX_CELL_PX)
        val cells = List(count) { i ->
            val left = PADDING_PX + (i % columns) * (cellPx + GAP_PX)
            val top = PADDING_PX + (i / columns) * (cellPx + GAP_PX)
            SheetCell(i + 1, SheetRect(left, top, cellPx, cellPx))
        }
        return ContactSheetGrid(
            columns, rows, cellPx, GAP_PX, PADDING_PX,
            widthPx = spacing(columns) + columns * cellPx,
            heightPx = spacing(rows) + rows * cellPx,
            badgeFontSizePx = maxOf(28, cellPx * 18 / 100),
            cells = cells,
        )
    }

    fun fitInsideCell(srcWidth: Int, srcHeight: Int, cell: SheetRect): SheetRect {
        require(srcWidth > 0 && srcHeight > 0 && cell.width > 0 && cell.height > 0)
        val scale = minOf(cell.width.toDouble() / srcWidth, cell.height.toDouble() / srcHeight)
        val width = maxOf(1, (srcWidth * scale).roundToInt())
        val height = maxOf(1, (srcHeight * scale).roundToInt())
        return SheetRect(cell.left + (cell.width - width) / 2, cell.top + (cell.height - height) / 2, width, height)
    }

    fun resolvePathForComparison(raw: String, home: String?, cwd: String?): String {
        val base = when {
            raw.startsWith("/") -> File(raw)
            raw == "~" && home != null -> File(home)
            raw.startsWith("~/") && home != null -> File(home, raw.substring(2))
            cwd != null -> File(cwd, raw)
            else -> File(raw)
        }
        return base.normalize().path
    }

    fun isSameResolvedPath(first: String, second: String, home: String?, cwd: String?): Boolean =
        resolvePathForComparison(first, home, cwd) == resolvePathForComparison(second, home, cwd)

    fun validateOutputPath(raw: String, optionName: String): String {
        if (raw.isBlank() || '\u0000' in raw || raw.endsWith('/') || raw.endsWith('\\')) {
            throw UsageException("--$optionName needs a file path")
        }
        return raw
    }
}
