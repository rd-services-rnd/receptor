import Foundation
import ReceptorCore

final class FileAuditStore: AuditStore, @unchecked Sendable {
    private enum StoredFile {
        case absent
        case read(Data)
        case unreadable
    }

    private static let newline = UInt8(ascii: "\n")

    let canAppend: Bool
    private let fileUrl: URL
    private let lock = NSLock()
    private var entries: [AuditEntry]

    init(folder: StorageFolder) {
        fileUrl = folder.fileUrl(.audit)
        switch Self.findStoredFile(at: fileUrl) {
        case .absent:
            canAppend = true
            entries = []
        case .unreadable:
            canAppend = false
            entries = []
        case .read(let data):
            Self.updateProtection(at: fileUrl)
            if let last = data.last, last != Self.newline {
                Self.appendNewline(at: fileUrl)
            }
            canAppend = true
            entries = Self.parseLines(data)
        }
    }

    func findLast() -> AuditEntry? {
        lock.withLock { entries.last }
    }

    func findFirst() -> AuditEntry? {
        lock.withLock { entries.first }
    }

    func append(_ entry: AuditEntry) {
        guard canAppend else {
            AppLog.record(.auditAppendRefusedUnreadFile)
            return
        }
        lock.withLock {
            entries.append(entry)
            appendLine(for: entry)
        }
    }

    func listRecent(limit: Int, actor: String?) -> [AuditEntry] {
        guard limit > 0 else {
            return []
        }
        return lock.withLock {
            Array(entries.reversed().lazy.filter { actor == nil || $0.actor == actor }.prefix(limit))
        }
    }

    func listAll() -> [AuditEntry] {
        lock.withLock { entries }
    }

    private func appendLine(for entry: AuditEntry) {
        do {
            var line = try JSONEncoder().encode(entry)
            line.append(Self.newline)
            let handle = try openForAppending()
            defer { Self.close(handle) }
            try handle.seekToEnd()
            try handle.write(contentsOf: line)
        } catch {
            AppLog.record(.auditAppendFailed)
        }
    }

    private func openForAppending() throws -> FileHandle {
        let fileManager = FileManager.default
        if !fileManager.fileExists(atPath: fileUrl.path(percentEncoded: false)) {
            fileManager.createFile(
                atPath: fileUrl.path(percentEncoded: false),
                contents: nil,
                attributes: [.protectionKey: StorageNames.fileProtection]
            )
        }
        return try FileHandle(forWritingTo: fileUrl)
    }

    private static func findStoredFile(at fileUrl: URL) -> StoredFile {
        guard FileManager.default.fileExists(atPath: fileUrl.path(percentEncoded: false)) else {
            return .absent
        }
        do {
            return .read(try Data(contentsOf: fileUrl))
        } catch {
            AppLog.record(.auditReadFailed)
            return .unreadable
        }
    }

    private static func parseLines(_ data: Data) -> [AuditEntry] {
        let decoder = JSONDecoder()
        var unreadable = 0
        var parsed: [AuditEntry] = []
        for line in data.split(separator: newline, omittingEmptySubsequences: true) {
            if let entry = try? decoder.decode(AuditEntry.self, from: Data(line)) {
                parsed.append(entry)
            } else {
                unreadable += 1
            }
        }
        if unreadable > 0 {
            AppLog.record(.auditLineUnreadable, code: unreadable)
        }
        return parsed
    }

    private static func appendNewline(at fileUrl: URL) {
        do {
            let handle = try FileHandle(forWritingTo: fileUrl)
            defer { close(handle) }
            try handle.seekToEnd()
            try handle.write(contentsOf: Data([newline]))
        } catch {
            AppLog.record(.auditAppendFailed)
        }
    }

    private static func updateProtection(at fileUrl: URL) {
        do {
            try FileManager.default.setAttributes(
                [.protectionKey: StorageNames.fileProtection],
                ofItemAtPath: fileUrl.path(percentEncoded: false)
            )
        } catch {
            AppLog.record(.auditProtectionFailed)
        }
    }

    private static func close(_ handle: FileHandle) {
        do {
            try handle.close()
        } catch {
            AppLog.record(.auditCloseFailed)
        }
    }
}
