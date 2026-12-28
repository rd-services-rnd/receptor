import Foundation
import SQLite3

final class PhotoIndexConnection {
    enum Value {
        case text(String?)
        case integer(Int64?)
        case blob(Data)
    }

    private let handle: OpaquePointer
    private static let schemaVersion = 2
    private static var transient: sqlite3_destructor_type { unsafeBitCast(-1, to: sqlite3_destructor_type.self) }

    init(url: URL) throws {
        let flags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX
            | SQLITE_OPEN_FILEPROTECTION_COMPLETEUNTILFIRSTUSERAUTHENTICATION
        var db: OpaquePointer?
        let code = sqlite3_open_v2(url.path(percentEncoded: false), &db, flags, nil)
        guard code == SQLITE_OK, let db else {
            sqlite3_close(db)
            throw PhotoIndexStorageError.unavailable(code: code)
        }
        handle = db
    }

    deinit {
        sqlite3_close(handle)
    }

    func prepareSchema() throws {
        try execute("PRAGMA busy_timeout = 5000")
        try execute("PRAGMA secure_delete = ON")
        let checks = try query("PRAGMA quick_check") { Self.string($0, 0) }
        guard checks == ["ok"] else { throw PhotoIndexStorageError.unavailable(code: SQLITE_CORRUPT) }
        let versions = try query("PRAGMA user_version") { Int(sqlite3_column_int($0, 0)) }
        guard versions == [0] || versions == [Self.schemaVersion] else {
            throw PhotoIndexStorageError.unavailable(code: SQLITE_FORMAT)
        }
        try execute("""
            CREATE TABLE IF NOT EXISTS photos (
                id TEXT PRIMARY KEY, modified_ms INTEGER, taken_at_ms INTEGER, labels_json TEXT,
                labeller_revision TEXT NOT NULL, recognized_text TEXT, text_revision TEXT NOT NULL,
                labels_unreadable INTEGER NOT NULL DEFAULT 0, text_unreadable INTEGER NOT NULL DEFAULT 0
            )
            """)
        try execute("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value BLOB NOT NULL)")
        if versions == [0] { try execute("PRAGMA user_version = \(Self.schemaVersion)") }
    }

    func execute(_ sql: String, _ values: [Value] = []) throws {
        _ = try query(sql, values) { _ in () }
    }

    func query<T>(_ sql: String, _ values: [Value] = [], read: (OpaquePointer) throws -> T) throws -> [T] {
        var prepared: OpaquePointer?
        try check(sqlite3_prepare_v2(handle, sql, -1, &prepared, nil))
        guard let statement = prepared else { throw PhotoIndexStorageError.unavailable(code: SQLITE_ERROR) }
        defer { sqlite3_finalize(statement) }
        for (offset, value) in values.enumerated() {
            let index = Int32(offset + 1)
            switch value {
            case .integer(let number?):
                try check(sqlite3_bind_int64(statement, index, number))
            case .text(let string?):
                try check(sqlite3_bind_text(statement, index, string, Int32(string.utf8.count), Self.transient))
            case .blob(let data):
                if data.isEmpty {
                    try check(sqlite3_bind_zeroblob(statement, index, 0))
                } else {
                    try data.withUnsafeBytes {
                        try check(sqlite3_bind_blob(statement, index, $0.baseAddress, Int32($0.count), Self.transient))
                    }
                }
            default:
                try check(sqlite3_bind_null(statement, index))
            }
        }
        var result: [T] = []
        while true {
            let code = sqlite3_step(statement)
            if code == SQLITE_DONE { return result }
            guard code == SQLITE_ROW else { throw PhotoIndexStorageError.unavailable(code: code) }
            result.append(try read(statement))
        }
    }

    static func string(_ statement: OpaquePointer, _ column: Int32) -> String? {
        guard let bytes = sqlite3_column_text(statement, column) else { return nil }
        let count = Int(sqlite3_column_bytes(statement, column))
        return String(decoding: UnsafeBufferPointer(start: bytes, count: count), as: UTF8.self)
    }

    static func integer(_ statement: OpaquePointer, _ column: Int32) -> Int64? {
        sqlite3_column_type(statement, column) == SQLITE_NULL ? nil : sqlite3_column_int64(statement, column)
    }

    private func check(_ code: Int32) throws {
        guard code == SQLITE_OK else { throw PhotoIndexStorageError.unavailable(code: code) }
    }
}
