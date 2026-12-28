package receptor.core.shared

import receptor.core.cli.UsageException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ContactSheetLayoutTest {
    @Test fun fullSheetHasSpaceBetweenNumberedSquaresAndReadableBadges() {
        val grid = ContactSheetLayout.plan(48)
        assertEquals(8, grid.columns)
        assertEquals(6, grid.rows)
        assertEquals(384, grid.cellPx)
        assertEquals(3144, grid.widthPx)
        assertEquals(2360, grid.heightPx)
        assertEquals(69, grid.badgeFontSizePx)
        assertTrue(grid.badgeFontSizePx * ContactSheetLayout.READABLE_PREVIEW_LONGEST_SIDE_PX / grid.widthPx >= 24)
        assertEquals((1..48).toList(), grid.cells.map { it.number })
        grid.cells.forEachIndexed { index, cell ->
            val left = 8 + (index % 8) * 392
            val top = 8 + (index / 8) * 392
            assertEquals(SheetRect(left, top, 384, 384), cell.rect)
            assertTrue(left + 384 <= grid.widthPx - 8 && top + 384 <= grid.heightPx - 8)
        }
    }

    @Test fun smallerSelectionsHaveLargerCells() {
        val grids = listOf(2, 4, 9, 16, 25, 36, 48).map { ContactSheetLayout.plan(it, adaptiveColumns = true) }
        assertEquals(listOf(2, 2, 3, 4, 5, 6, 8), grids.map { it.columns })
        assertEquals(listOf(1024, 1024, 1024, 776, 619, 514, 384), grids.map { it.cellPx })
        for (count in 1..48) for (adaptive in listOf(false, true)) {
            val grid = ContactSheetLayout.plan(count, adaptive)
            assertTrue(grid.widthPx < 4096 && grid.heightPx < 4096)
            assertEquals(count, grid.cells.size)
            if (!adaptive) assertEquals(minOf(count, 8), grid.columns)
        }
        for (count in listOf(0, 49)) assertFailsWith<IllegalArgumentException> { ContactSheetLayout.plan(count) }
    }

    @Test fun fittedPhotosAreCentredWithoutCropping() {
        val cell = SheetRect(8, 16, 384, 384)
        assertEquals(SheetRect(8, 64, 384, 288), ContactSheetLayout.fitInsideCell(400, 300, cell))
        assertEquals(SheetRect(56, 16, 288, 384), ContactSheetLayout.fitInsideCell(300, 400, cell))
        assertEquals(cell, ContactSheetLayout.fitInsideCell(12, 12, cell))
        assertEquals(SheetRect(8, 207, 384, 1), ContactSheetLayout.fitInsideCell(10000, 1, cell))
        assertEquals(SheetRect(199, 16, 1, 384), ContactSheetLayout.fitInsideCell(1, 10000, cell))
        assertFailsWith<IllegalArgumentException> { ContactSheetLayout.fitInsideCell(0, 1, cell) }
    }

    @Test fun outputPathsKeepSpacesAndRejectDirectoriesAndNul() {
        for (path in listOf("", " ", "a\u0000b", "dir/", "dir\\")) {
            val error = assertFailsWith<UsageException> { ContactSheetLayout.validateOutputPath(path, "sheet") }
            assertEquals("--sheet needs a file path", error.message)
        }
        assertEquals(" x ", ContactSheetLayout.validateOutputPath(" x ", "out"))
    }

    @Test fun sheetPathsResolveAgainstHomeAndWorkingDirectory() {
        val home = "/home/agent"
        val cwd = "/home/agent/work"
        fun same(first: String, second: String) = ContactSheetLayout.isSameResolvedPath(first, second, home, cwd)
        assertTrue(same("./a.jpg", "a.jpg"))
        assertTrue(same("dir/../a.jpg", "a.jpg"))
        assertTrue(same("~/a.jpg", "/home/agent/a.jpg"))
        assertTrue(same("a.jpg", "/home/agent/work/a.jpg"))
        assertFalse(same("a.jpg", "~/a.jpg"))
        assertEquals(home, ContactSheetLayout.resolvePathForComparison("~", home, cwd))
        assertEquals("a.jpg", ContactSheetLayout.resolvePathForComparison("./a.jpg", null, null))
        assertEquals("~/a.jpg", ContactSheetLayout.resolvePathForComparison("~/a.jpg", null, null))
    }
}
