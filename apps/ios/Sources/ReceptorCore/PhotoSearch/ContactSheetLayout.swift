import Foundation

public struct SheetRect: Sendable, Equatable {
    public let left: Int
    public let top: Int
    public let width: Int
    public let height: Int

    public init(left: Int, top: Int, width: Int, height: Int) {
        self.left = left
        self.top = top
        self.width = width
        self.height = height
    }
}

public struct SheetCell: Sendable, Equatable {
    public let number: Int
    public let rect: SheetRect
}

public struct ContactSheetGrid: Sendable, Equatable {
    public let columns: Int
    public let rows: Int
    public let cellPx: Int
    public let widthPx: Int
    public let heightPx: Int
    public let badgeFontSizePx: Int
    public let cells: [SheetCell]
}

public struct PhotoSheetEntry: Sendable, Equatable {
    public let number: Int
    public let id: String
    public let isMissing: Bool

    public init(number: Int, id: String, isMissing: Bool) {
        self.number = number
        self.id = id
        self.isMissing = isMissing
    }
}

public struct PhotoSheetRequest: Sendable, Equatable {
    public let photoIds: [String]
    public let adaptiveColumns: Bool

    public init(photoIds: [String], adaptiveColumns: Bool) {
        self.photoIds = photoIds
        self.adaptiveColumns = adaptiveColumns
    }
}

public struct PhotoSheetResult: Sendable, Equatable {
    public let jpeg: Data
    public let width: Int
    public let height: Int
    public let entries: [PhotoSheetEntry]
    public let timedOutCount: Int

    public var drawnCount: Int { entries.count(where: { !$0.isMissing }) }
    public var unopened: [PhotoSheetEntry] { entries.dropLast(timedOutCount).filter(\.isMissing) }

    public init(jpeg: Data, width: Int, height: Int, entries: [PhotoSheetEntry], timedOutCount: Int) {
        self.jpeg = jpeg
        self.width = width
        self.height = height
        self.entries = entries
        self.timedOutCount = timedOutCount
    }
}

public enum ContactSheetLayout {
    public static let minSheetPhotos = 2
    public static let maxSheetPhotos = 48
    public static let defaultColumns = 8
    public static let maxSheetSidePx = 3144
    public static let maxCellPx = 1024
    public static let gapPx = 8
    public static let paddingPx = 8
    public static let readablePreviewLongestSidePx = 1568

    public static func chooseColumns(count: Int, adaptiveColumns: Bool) -> Int {
        precondition((1...maxSheetPhotos).contains(count))
        guard adaptiveColumns else { return min(count, defaultColumns) }
        if count <= 2 { return count }
        for columns in 2...6 where count <= columns * columns { return columns }
        return defaultColumns
    }

    public static func plan(count: Int, adaptiveColumns: Bool = false) -> ContactSheetGrid {
        let columns = chooseColumns(count: count, adaptiveColumns: adaptiveColumns)
        let rows = (count + columns - 1) / columns
        let longest = max(columns, rows)
        let cellPx = max(1, min(maxCellPx, (maxSheetSidePx - spacing(longest)) / longest))
        let cells = (0..<count).map { index in
            let rect = SheetRect(
                left: paddingPx + index % columns * (cellPx + gapPx),
                top: paddingPx + index / columns * (cellPx + gapPx),
                width: cellPx, height: cellPx
            )
            return SheetCell(number: index + 1, rect: rect)
        }
        return ContactSheetGrid(
            columns: columns, rows: rows, cellPx: cellPx,
            widthPx: spacing(columns) + columns * cellPx, heightPx: spacing(rows) + rows * cellPx,
            badgeFontSizePx: max(28, cellPx * 18 / 100), cells: cells
        )
    }

    private static func spacing(_ cells: Int) -> Int {
        2 * paddingPx + (cells - 1) * gapPx
    }

    public static func fitInsideCell(srcWidth: Int, srcHeight: Int, cell: SheetRect) -> SheetRect {
        precondition(srcWidth > 0 && srcHeight > 0)
        let scale = min(Double(cell.width) / Double(srcWidth), Double(cell.height) / Double(srcHeight))
        let width = max(1, Int((Double(srcWidth) * scale).rounded()))
        let height = max(1, Int((Double(srcHeight) * scale).rounded()))
        return SheetRect(
            left: cell.left + (cell.width - width) / 2, top: cell.top + (cell.height - height) / 2,
            width: width, height: height
        )
    }

    public static func validateOutputPath(_ raw: String, optionName: String) throws -> String {
        guard !raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              !raw.contains("\0"), !raw.hasSuffix("/"), !raw.hasSuffix("\\") else {
            throw UsageError("--\(optionName) needs a file path")
        }
        return raw
    }

    public static func validatePhotoIds(_ ids: [String]) throws -> [String] {
        guard ids.count >= minSheetPhotos else { throw UsageError("give between \(minSheetPhotos) and \(maxSheetPhotos) photo ids") }
        guard ids.count <= maxSheetPhotos else { throw UsageError("give at most \(maxSheetPhotos) photo ids") }
        return ids
    }

    public static let truncatedNote = "Note: contact sheet shows the first \(maxSheetPhotos) photos."
    public static let noMatchSheetNote = "Note: no photos matched, so no contact sheet was saved."

    public static func formatSavedNote(writtenPath: String, sheet: PhotoSheetResult) -> String {
        "Note: contact sheet saved to \(writtenPath) (\(sheet.width)x\(sheet.height), \(sheet.jpeg.count) bytes)."
    }

    public static func formatSheetNotes(unopened: [PhotoSheetEntry], timedOutCount: Int) -> [String] {
        var notes: [String] = []
        if !unopened.isEmpty {
            let list = unopened.map { "#\($0.number) (\($0.id))" }.joined(separator: ", ")
            notes.append("Note: couldn't open for the sheet: \(list).")
        }
        if timedOutCount > 0 {
            notes.append("Note: contact sheet stopped early; \(photoCount(timedOutCount)) missing.")
        }
        return notes
    }

    public static func describeSheet(count: Int?) -> String {
        guard let count else { return "Made a photo contact sheet" }
        return "Made a contact sheet of \(photoCount(count))"
    }

    private static func photoCount(_ count: Int) -> String {
        count == 1 ? "1 photo" : "\(count) photos"
    }
}
