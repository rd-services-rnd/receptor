import Foundation
import ReceptorCore

struct ConnectionFile: Sendable {
    let url: URL
    var protection: Data.WritingOptions = []
    private static let newline: UInt8 = 10

    func load() throws -> [ConnectionEvent] {
        let data: Data
        do {
            data = try Data(contentsOf: url)
        } catch CocoaError.fileReadNoSuchFile {
            return []
        }
        let decoder = JSONDecoder()
        let end = data.lastIndex(of: Self.newline).map { $0 + 1 } ?? 0
        let entries = try data.prefix(end).split(separator: Self.newline).map {
            try decoder.decode(ConnectionEvent.self, from: Data($0))
        }
        if end < data.count {
            try write { try $0.truncate(atOffset: UInt64(end)) }
        }
        return entries
    }

    func append(_ event: ConnectionEvent) throws {
        let bytes = try Self.line(event)
        if !FileManager.default.fileExists(atPath: url.path) {
            try bytes.write(to: url, options: [.atomic, protection])
            return
        }
        try write { file in
            try file.seekToEnd()
            try file.write(contentsOf: bytes)
        }
    }

    func replace(_ entries: [ConnectionEvent]) throws {
        var bytes = Data()
        for entry in entries { bytes.append(try Self.line(entry)) }
        try bytes.write(to: url, options: [.atomic, protection])
    }

    private static func line(_ event: ConnectionEvent) throws -> Data {
        var bytes = try JSONEncoder().encode(event)
        bytes.append(newline)
        return bytes
    }

    private func write(_ operation: (FileHandle) throws -> Void) throws {
        let file = try FileHandle(forWritingTo: url)
        defer { file.closeFile() }
        try operation(file)
        try file.synchronize()
    }
}
