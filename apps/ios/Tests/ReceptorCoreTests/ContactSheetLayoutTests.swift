import Foundation
import ReceptorCore
import Testing

struct ContactSheetLayoutTests {
    @Test func fixedAndAdaptiveColumnCounts() {
        for count in 1...48 {
            #expect(ContactSheetLayout.chooseColumns(count: count, adaptiveColumns: false) == min(8, count))
        }
        for (count, columns) in [
            (1, 1), (2, 2), (3, 2), (4, 2), (5, 3), (9, 3), (10, 4), (16, 4),
            (17, 5), (25, 5), (26, 6), (36, 6), (37, 8), (48, 8)
        ] {
            #expect(ContactSheetLayout.chooseColumns(count: count, adaptiveColumns: true) == columns)
        }
    }

    @Test func fullSheetUsesReadableNumberedSquaresWithEvenGaps() {
        let grid = ContactSheetLayout.plan(count: 48)
        #expect(grid.columns == 8)
        #expect(grid.rows == 6)
        #expect(grid.cellPx == 384)
        #expect(grid.widthPx == 3144)
        #expect(grid.heightPx == 2360)
        #expect(grid.badgeFontSizePx == 69)
        #expect(grid.badgeFontSizePx * ContactSheetLayout.readablePreviewLongestSidePx / grid.widthPx >= 34)
        #expect(grid.cells.map(\.number) == Array(1...48))
        for (index, cell) in grid.cells.enumerated() {
            let expected = SheetRect(left: 8 + index % 8 * 392, top: 8 + index / 8 * 392, width: 384, height: 384)
            #expect(cell.rect == expected)
            #expect(cell.rect.left + cell.rect.width <= grid.widthPx - 8)
            #expect(cell.rect.top + cell.rect.height <= grid.heightPx - 8)
        }
    }

    @Test func adaptiveCellsGrowUpToTheCap() {
        for (count, columns, size) in [(2, 2, 1024), (4, 2, 1024), (9, 3, 1024), (16, 4, 776), (25, 5, 619), (36, 6, 514), (48, 8, 384)] {
            let grid = ContactSheetLayout.plan(count: count, adaptiveColumns: true)
            #expect(grid.columns == columns)
            #expect(grid.cellPx == size)
            #expect(max(grid.widthPx, grid.heightPx) < 4096)
        }
    }

    @Test func wholeImagesAreCentredAndNeverDisappear() {
        let square = SheetRect(left: 8, top: 16, width: 384, height: 384)
        for (width, height, expected) in [
            (400, 300, SheetRect(left: 8, top: 64, width: 384, height: 288)),
            (300, 400, SheetRect(left: 56, top: 16, width: 288, height: 384)),
            (12, 12, square),
            (10_000, 1, SheetRect(left: 8, top: 207, width: 384, height: 1)),
            (1, 10_000, SheetRect(left: 199, top: 16, width: 1, height: 384))
        ] {
            #expect(ContactSheetLayout.fitInsideCell(srcWidth: width, srcHeight: height, cell: square) == expected)
        }
        let cell = SheetRect(left: 12, top: 20, width: 100, height: 100)
        for (width, height, expected) in [
            (200, 100, SheetRect(left: 12, top: 45, width: 100, height: 50)),
            (100, 200, SheetRect(left: 37, top: 20, width: 50, height: 100)),
            (2, 2, cell),
            (100_000, 1, SheetRect(left: 12, top: 69, width: 100, height: 1)),
            (1, 100_000, SheetRect(left: 61, top: 20, width: 1, height: 100))
        ] {
            #expect(ContactSheetLayout.fitInsideCell(srcWidth: width, srcHeight: height, cell: cell) == expected)
        }
    }

    @Test func invalidFileNamesAndPhotoCountsGiveUsageErrors() throws {
        for path in ["", " \n", "a\0b", "a/", "a\\"] {
            #expect(throws: UsageError("--sheet needs a file path")) {
                try ContactSheetLayout.validateOutputPath(path, optionName: "sheet")
            }
        }
        #expect(try ContactSheetLayout.validateOutputPath("my sheet.jpg", optionName: "out") == "my sheet.jpg")
        #expect(try ContactSheetLayout.validateOutputPath(" x ", optionName: "out") == " x ")
        for count in [0, 1, 49] {
            let message = count == 49 ? "give at most 48 photo ids" : "give between 2 and 48 photo ids"
            #expect(throws: UsageError(message)) { try ContactSheetLayout.validatePhotoIds(Array(repeating: "p", count: count)) }
        }
        for count in [2, 48] {
            let ids = (0..<count).map(String.init)
            #expect(try ContactSheetLayout.validatePhotoIds(ids) == ids)
        }
    }

    @Test func savedNotesDistinguishUnopenedAndTimedOutPhotos() {
        let sheet = PhotoSheetResult(
            jpeg: Data([1, 2]), width: 10, height: 20,
            entries: (1...4).map { PhotoSheetEntry(number: $0, id: "id\($0)", isMissing: $0 != 2) }, timedOutCount: 1
        )
        #expect(sheet.drawnCount == 1)
        #expect(ContactSheetLayout.formatSavedNote(writtenPath: "out/a.jpg", sheet: sheet)
            == "Note: contact sheet saved to out/a.jpg (10x20, 2 bytes).")
        #expect(ContactSheetLayout.formatSheetNotes(unopened: sheet.unopened, timedOutCount: sheet.timedOutCount) == [
            "Note: couldn't open for the sheet: #1 (id1), #3 (id3).", "Note: contact sheet stopped early; 1 photo missing."
        ])
        #expect(ContactSheetLayout.formatSheetNotes(unopened: [], timedOutCount: 2) == ["Note: contact sheet stopped early; 2 photos missing."])
        #expect(ContactSheetLayout.formatSheetNotes(unopened: [], timedOutCount: 0).isEmpty)
    }

    @Test func activityOnlyDescribesTheCount() {
        #expect(ContactSheetLayout.describeSheet(count: nil) == "Made a photo contact sheet")
        #expect(ContactSheetLayout.describeSheet(count: 1) == "Made a contact sheet of 1 photo")
        #expect(ContactSheetLayout.describeSheet(count: 2) == "Made a contact sheet of 2 photos")
    }
}
