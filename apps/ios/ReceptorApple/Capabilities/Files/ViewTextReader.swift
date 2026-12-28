import Foundation
import ReceptorCore

struct ViewTextSlice: Sendable, Equatable {
    let first: Int
    let last: Int
    let more: Bool
    let cut: Bool
    let text: String
}

enum ViewTextReader {
    static let maxTextBytes = 16 * 1024
    static let chunkBytes = 64 * 1024
    static let sniffBytes = 8 * 1024
    private static let newline: UInt8 = 0x0a
    private static let nul: UInt8 = 0

    static func isBinary(_ head: Data) -> Bool {
        head.prefix(sniffBytes).contains(nul)
    }

    static func read(_ handle: FileHandle, range: ViewInput.LineRange) throws -> ViewTextSlice {
        var collector = LineCollector(range: range, maxBytes: maxTextBytes)
        var pending = Data()
        while !collector.isDone, let chunk = try handle.read(upToCount: chunkBytes), !chunk.isEmpty {
            var start = chunk.startIndex
            while !collector.isDone, let end = chunk[start...].firstIndex(of: newline) {
                appendCapped(&pending, chunk[start...end])
                collector.take(pending)
                pending.removeAll(keepingCapacity: true)
                start = chunk.index(after: end)
            }
            appendCapped(&pending, chunk[start...])
        }
        if !collector.isDone && !pending.isEmpty {
            collector.take(pending)
        }
        return collector.build()
    }

    private static func appendCapped(_ pending: inout Data, _ bytes: Data.SubSequence) {
        let roomBytes = maxTextBytes + 1 - pending.count
        guard roomBytes > 0 else {
            return
        }
        pending.append(bytes.prefix(roomBytes))
    }
}

private struct LineCollector {
    let range: ViewInput.LineRange
    let maxBytes: Int
    var lineNumber = 0
    var lastTaken: Int?
    var collected = Data()
    var more = false
    var cut = false
    var isDone = false

    init(range: ViewInput.LineRange, maxBytes: Int) {
        self.range = range
        self.maxBytes = maxBytes
    }

    mutating func take(_ line: Data) {
        lineNumber += 1
        if lineNumber < range.first {
            return
        }
        if lineNumber > range.last {
            more = true
            isDone = true
            return
        }
        guard collected.count + line.count <= maxBytes else {
            if lastTaken == nil {
                collected.append(line.prefix(maxBytes))
                lastTaken = lineNumber
            }
            cut = true
            more = true
            isDone = true
            return
        }
        collected.append(line)
        lastTaken = lineNumber
    }

    func build() -> ViewTextSlice {
        ViewTextSlice(
            first: range.first,
            last: lastTaken ?? range.first - 1,
            more: more,
            cut: cut,
            text: String(decoding: collected, as: UTF8.self)
        )
    }
}
