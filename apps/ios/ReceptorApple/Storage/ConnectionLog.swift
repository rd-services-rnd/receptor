import Foundation
import ReceptorCore

final class ConnectionLog: Sendable {
    static let shared = ConnectionLog()
    let journal: ConnectionJournal
    let record: ConnectionRecorder

    private init() {
        let clock = SystemClock()
        let journal = ConnectionJournal(clock: clock, load: Self.load, append: Self.append, save: Self.save)
        self.journal = journal
        let (events, sink) = AsyncStream.makeStream(
            of: (ContinuousClock.Instant, ConnectionEvent).self,
            bufferingPolicy: .bufferingNewest(ConnectionHistory.limit)
        )
        record = { event in
            sink.yield((.now, ConnectionEvent(atMs: clock.nowMs(), event: event)))
        }
        Task.detached(priority: .utility) {
            for await (instant, event) in events { await journal.append(event, queuedAt: instant) }
        }
    }

    private static var file: ConnectionFile {
        let url = URL.applicationSupportDirectory
            .appending(path: "Diagnostics", directoryHint: .isDirectory)
            .appending(path: StorageFileName.connectionHistory.rawValue)
        return ConnectionFile(url: url, protection: StorageNames.dataWriteProtection)
    }

    private static func load() -> [ConnectionEvent]? {
        do {
            var folder = file.url.deletingLastPathComponent()
            try FileManager.default.createDirectory(
                at: folder, withIntermediateDirectories: true,
                attributes: [.protectionKey: StorageNames.fileProtection]
            )
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try folder.setResourceValues(values)
            return try file.load()
        } catch {
            AppLog.record(.historyReadFailed)
            return nil
        }
    }

    private static func append(_ event: ConnectionEvent) -> Bool {
        write { try file.append(event) }
    }

    private static func save(_ entries: [ConnectionEvent]) -> Bool {
        write { try file.replace(entries) }
    }

    private static func write(_ operation: () throws -> Void) -> Bool {
        do {
            try operation()
            return true
        } catch {
            AppLog.record(.historyWriteFailed)
            return false
        }
    }
}
