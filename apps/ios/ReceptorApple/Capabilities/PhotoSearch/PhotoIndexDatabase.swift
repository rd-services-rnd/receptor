import Foundation
import ReceptorCore
import SQLite3

enum PhotoIndexStorageError: Error, Sendable, Equatable {
    case lockedBeforeFirstUnlock
    case unavailable(code: Int32)
}

protocol PhotoIndexStoring: Sendable {
    func listRows() throws -> [String: IndexedPhoto]
    func findRow(id: String) throws -> IndexedPhoto?
    func saveRow(_ row: IndexedPhoto) throws
    func deleteIds(_ ids: Set<String>) throws
    func clearSwitchData(_ switchKind: PhotoSearchSwitch, otherSwitchOn: Bool) throws
    func clearAll() throws
    func sizeBytes() -> Int64
    func findChangeTokenData() throws -> Data?
    func saveChangeTokenData(_ data: Data?) throws
    func isFullScanComplete() throws -> Bool
    func setFullScanComplete(_ isComplete: Bool) throws
}

final class PhotoIndexDatabase: PhotoIndexStoring, @unchecked Sendable {
    private enum Key: String {
        case token, fullScanComplete
    }

    private static let columns = "id, modified_ms, taken_at_ms, labels_json, labeller_revision, recognized_text, text_revision, "
        + "labels_unreadable, text_unreadable"
    private let lock = NSLock()
    private let directory: URL
    private let isProtectedDataAvailable: @Sendable () -> Bool
    private var connection: PhotoIndexConnection?

    convenience init(folder: StorageFolder, isProtectedDataAvailable: @escaping @Sendable () -> Bool = { true }) {
        self.init(directory: folder.url.appending(path: "photo-search", directoryHint: .isDirectory),
                  isProtectedDataAvailable: isProtectedDataAvailable)
    }

    init(directory: URL, isProtectedDataAvailable: @escaping @Sendable () -> Bool = { true }) {
        self.directory = directory
        self.isProtectedDataAvailable = isProtectedDataAvailable
    }

    func listRows() throws -> [String: IndexedPhoto] {
        try withDatabase { db in
            let rows = try db.query("SELECT \(Self.columns) FROM photos", read: Self.parseRow)
            return Dictionary(rows.map { ($0.id, $0) }, uniquingKeysWith: { _, last in last })
        }
    }

    func findRow(id: String) throws -> IndexedPhoto? {
        try withDatabase { db in
            try db.query("SELECT \(Self.columns) FROM photos WHERE id = ?", [.text(id)], read: Self.parseRow).first
        }
    }

    private static func parseRow(_ statement: OpaquePointer) throws -> IndexedPhoto {
        guard let id = PhotoIndexConnection.string(statement, 0),
              let labeller = PhotoIndexConnection.string(statement, 4),
              let text = PhotoIndexConnection.string(statement, 6) else {
            throw PhotoIndexStorageError.unavailable(code: SQLITE_CORRUPT)
        }
        let labels: [PhotoLabel]?
        do {
            labels = try PhotoIndexConnection.string(statement, 3).map {
                try JSONDecoder().decode([PhotoLabel].self, from: Data($0.utf8))
            }
        } catch {
            throw PhotoIndexStorageError.unavailable(code: SQLITE_CORRUPT)
        }
        return IndexedPhoto(
            id: id, modifiedMs: PhotoIndexConnection.integer(statement, 1), takenAtMs: PhotoIndexConnection.integer(statement, 2),
            labels: labels, labellerRevision: labeller, recognizedText: PhotoIndexConnection.string(statement, 5),
            textRevision: text, isLabelsUnreadable: sqlite3_column_int(statement, 7) != 0,
            isTextUnreadable: sqlite3_column_int(statement, 8) != 0
        )
    }

    func saveRow(_ row: IndexedPhoto) throws {
        let json = try row.labels.map { String(decoding: try JSONEncoder().encode($0), as: UTF8.self) }
        try withDatabase { db in
            try db.execute("INSERT OR REPLACE INTO photos (\(Self.columns)) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", [
                .text(row.id), .integer(row.modifiedMs), .integer(row.takenAtMs), .text(json),
                .text(row.labellerRevision), .text(row.recognizedText), .text(row.textRevision),
                .integer(row.isLabelsUnreadable ? 1 : 0), .integer(row.isTextUnreadable ? 1 : 0)
            ])
        }
    }

    func deleteIds(_ ids: Set<String>) throws {
        guard !ids.isEmpty else { return }
        try withDatabase { db in
            try db.execute("BEGIN IMMEDIATE")
            do {
                for id in ids { try db.execute("DELETE FROM photos WHERE id = ?", [.text(id)]) }
                try db.execute("COMMIT")
            } catch {
                do { try db.execute("ROLLBACK") }
                catch { PhotoSearchLog.record(.indexFailed) }
                throw error
            }
        }
    }

    func clearSwitchData(_ switchKind: PhotoSearchSwitch, otherSwitchOn: Bool) throws {
        guard otherSwitchOn else { return try clearAll() }
        try withDatabase { db in
            switch switchKind {
            case .subject: try db.execute("UPDATE photos SET labels_json = NULL, labeller_revision = '', labels_unreadable = 0")
            case .text: try db.execute("UPDATE photos SET recognized_text = NULL, text_revision = '', text_unreadable = 0")
            }
            try db.execute("""
                DELETE FROM photos WHERE labels_json IS NULL AND labeller_revision = '' AND labels_unreadable = 0
                    AND recognized_text IS NULL AND text_revision = '' AND text_unreadable = 0
                """)
            try db.execute("VACUUM")
        }
    }

    func clearAll() throws {
        try lock.withLock {
            try requireUnlocked()
            try removeDirectory()
        }
    }

    private func removeDirectory() throws {
        connection = nil
        if FileManager.default.fileExists(atPath: directory.path(percentEncoded: false)) {
            try FileManager.default.removeItem(at: directory)
        }
    }

    func sizeBytes() -> Int64 {
        lock.withLock {
            let keys: Set<URLResourceKey> = [.isRegularFileKey, .fileSizeKey]
            guard FileManager.default.fileExists(atPath: directory.path(percentEncoded: false)) else { return 0 }
            do {
                let files = try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: Array(keys))
                return try files.reduce(Int64(0)) { size, url in
                    let values = try url.resourceValues(forKeys: keys)
                    return size + (values.isRegularFile == true ? Int64(values.fileSize ?? 0) : 0)
                }
            } catch {
                PhotoSearchLog.record(.indexSizeFailed)
                return 0
            }
        }
    }

    func findChangeTokenData() throws -> Data? { try findValue(.token) }
    func saveChangeTokenData(_ data: Data?) throws { try saveValue(.token, data) }
    func isFullScanComplete() throws -> Bool { try findValue(.fullScanComplete) == Data([1]) }
    func setFullScanComplete(_ isComplete: Bool) throws { try saveValue(.fullScanComplete, Data([isComplete ? 1 : 0])) }

    private func findValue(_ key: Key) throws -> Data? {
        try withDatabase { db in
            try db.query("SELECT value FROM meta WHERE key = ?", [.text(key.rawValue)]) { statement in
                guard let bytes = sqlite3_column_blob(statement, 0) else { return Data() }
                return Data(bytes: bytes, count: Int(sqlite3_column_bytes(statement, 0)))
            }.first
        }
    }

    private func saveValue(_ key: Key, _ data: Data?) throws {
        try withDatabase { db in
            if let data {
                try db.execute("INSERT OR REPLACE INTO meta (key, value) VALUES (?, ?)", [.text(key.rawValue), .blob(data)])
            } else {
                try db.execute("DELETE FROM meta WHERE key = ?", [.text(key.rawValue)])
            }
        }
    }

    private func withDatabase<T>(_ body: (PhotoIndexConnection) throws -> T) throws -> T {
        try lock.withLock {
            try requireUnlocked()
            do {
                return try body(open())
            } catch PhotoIndexStorageError.unavailable(let code) {
                if [SQLITE_CANTOPEN, SQLITE_PERM, SQLITE_AUTH].contains(code) { try requireUnlocked() }
                guard [SQLITE_CORRUPT, SQLITE_NOTADB, SQLITE_FORMAT].contains(code) else {
                    throw PhotoIndexStorageError.unavailable(code: code)
                }
                PhotoSearchLog.record(.indexCorruptOrUnknownVersion, code: Int(code))
                try requireUnlocked()
                try removeDirectory()
                return try body(open())
            }
        }
    }

    private func requireUnlocked() throws {
        guard isProtectedDataAvailable() else {
            PhotoSearchLog.record(.indexOpenLocked)
            throw PhotoIndexStorageError.lockedBeforeFirstUnlock
        }
    }

    private func open() throws -> PhotoIndexConnection {
        if let connection { return connection }
        try FileManager.default.createDirectory(
            at: directory, withIntermediateDirectories: true, attributes: [.protectionKey: StorageNames.fileProtection]
        )
        try protect(directory)
        let url = directory.appending(path: "index.db")
        let db = try PhotoIndexConnection(url: url)
        try protect(url)
        try db.prepareSchema()
        connection = db
        return db
    }

    private func protect(_ location: URL) throws {
        var url = location
        try FileManager.default.setAttributes([.protectionKey: StorageNames.fileProtection], ofItemAtPath: url.path(percentEncoded: false))
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try url.setResourceValues(values)
    }
}
