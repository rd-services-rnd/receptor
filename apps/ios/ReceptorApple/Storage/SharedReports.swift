import Foundation
import ReceptorCore

enum SharedReports {
    private static let folder = ReportFolder(
        url: URL.temporaryDirectory.appending(path: "Diagnostics reports", directoryHint: .isDirectory),
        protection: StorageNames.dataWriteProtection
    )

    static func create(_ events: [ConnectionEvent]) async -> ReportFile? {
        do {
            return try await folder.create(events, at: Date(), zone: .autoupdatingCurrent)
        } catch {
            AppLog.record(.reportNotMade)
            return nil
        }
    }

    static func delete(_ file: ReportFile) {
        do {
            try folder.delete(file)
        } catch {
            AppLog.record(.reportNotRemoved)
        }
    }

    static func deleteLeftovers() {
        do {
            try folder.deletePreviousLaunches()
        } catch {
            AppLog.record(.reportNotRemoved)
        }
    }
}
