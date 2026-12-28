import Foundation
import ReceptorCore

protocol PhotoSheetBuilding: Sendable {
    func build(_ request: PhotoSheetRequest, deadlineMs: Int64) async throws -> PhotoSheetResult
}

final class PhotoSheetBuilder: PhotoSheetBuilding {
    private let library: any PhotoSearchLibraryAccessing
    private let clock: any ReceptorCore.Clock
    private let sheetBudgetMs: Int64

    init(library: any PhotoSearchLibraryAccessing, clock: any ReceptorCore.Clock, sheetBudgetMs: Int64 = 15_000) {
        self.library = library
        self.clock = clock
        self.sheetBudgetMs = sheetBudgetMs
    }

    func build(_ request: PhotoSheetRequest, deadlineMs: Int64) async throws -> PhotoSheetResult {
        try Task.checkCancellation()
        let limitMs = min(deadlineMs, clock.nowMs() + sheetBudgetMs)
        let grid = ContactSheetLayout.plan(count: request.photoIds.count, adaptiveColumns: request.adaptiveColumns)
        let canvas = try PhotoSheetCanvas(grid: grid)
        var entries: [PhotoSheetEntry] = []
        var timedOutCount = 0
        for (cell, id) in zip(grid.cells, request.photoIds) {
            try Task.checkCancellation()
            var drawn = false
            if timedOutCount > 0 || clock.nowMs() >= limitMs {
                timedOutCount += 1
            } else if canRead(id) {
                let loaded = await library.loadSheetThumbnail(id: id, maxPx: grid.cellPx)
                try Task.checkCancellation()
                switch loaded {
                case .cancelled: throw CancellationError()
                case .image(let image, let orientation):
                    if canRead(id) {
                        drawn = canvas.drawPhoto(image, orientation: orientation, in: cell)
                    }
                default: break
                }
            }
            try autoreleasepool { try canvas.drawBadge(number: cell.number, in: cell) }
            entries.append(PhotoSheetEntry(number: cell.number, id: id, isMissing: !drawn))
        }
        try Task.checkCancellation()
        guard let jpeg = autoreleasepool(invoking: { canvas.encodeJpeg() }) else {
            PhotoSearchLog.record(.sheetEncodeFailed)
            throw PhotoSheetCanvas.failure
        }
        try Task.checkCancellation()
        return PhotoSheetResult(
            jpeg: jpeg, width: grid.widthPx, height: grid.heightPx, entries: entries, timedOutCount: timedOutCount
        )
    }

    private func canRead(_ id: String) -> Bool {
        let access = library.findAccess()
        return (access == .granted || access == .limited) && library.listPermittedIds(among: [id]).contains(id)
    }
}
