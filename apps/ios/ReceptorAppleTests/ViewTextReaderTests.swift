import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct ViewTextReaderTests {
    private func read(_ text: String, first: Int, last: Int) throws -> ViewTextSlice {
        let url = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try Data(text.utf8).write(to: url)
        defer { removeRecordingFailure(url) }
        let handle = try FileHandle(forReadingFrom: url)
        defer { closeRecordingFailure(handle) }
        return try ViewTextReader.read(handle, range: ViewInput.LineRange(first: first, last: last))
    }

    private func removeRecordingFailure(_ url: URL) {
        do {
            try FileManager.default.removeItem(at: url)
        } catch {
            Issue.record(error)
        }
    }

    private func closeRecordingFailure(_ handle: FileHandle) {
        do {
            try handle.close()
        } catch {
            Issue.record(error)
        }
    }

    @Test func aRangePastTheEndHasNoLines() throws {
        let slice = try read("a\nb\n", first: 5, last: 9)

        #expect(slice == ViewTextSlice(first: 5, last: 4, more: false, cut: false, text: ""))
    }

    @Test func aLongFileIsCutAtSixteenKilobytes() throws {
        let line = String(repeating: "x", count: 99) + "\n"
        let slice = try read(String(repeating: line, count: 400), first: 1, last: 400)

        #expect(slice.cut)
        #expect(slice.more)
        #expect(slice.last == 163)
        #expect(slice.text.utf8.count == 16_300)
    }

    @Test func oneHugeLineIsCutRatherThanDropped() throws {
        let slice = try read(String(repeating: "y", count: 20_000), first: 1, last: 10)

        #expect(slice.last == 1)
        #expect(slice.cut)
        #expect(slice.text.utf8.count == ViewTextReader.maxTextBytes)
    }
}
