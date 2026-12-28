import Foundation
import Testing
@testable import ConnectionDiagnostics
import ReceptorCore

struct ReportFolderTests {
    private let folder = ReportFolder(url: FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory))
    private let events = [
        ConnectionEvent(atMs: 1, event: .networkChanged(network: .wifi, isWorking: true)),
        ConnectionEvent(atMs: 2, event: .socketOpened(clockSkewMs: nil)),
    ]
    private let date = Date(timeIntervalSince1970: 1_798_383_900)

    private var isThere: Bool {
        FileManager.default.fileExists(atPath: folder.url.path(percentEncoded: false))
    }

    @Test func theNameSaysWhatItIsAndWhenItWasMade() throws {
        let sydney = try #require(TimeZone(identifier: "Australia/Sydney"))
        #expect(ReportFolder.buildName(at: date, zone: .gmt) == "Receptor report 2026-12-27 15.05.json")
        #expect(ReportFolder.buildName(at: date, zone: sydney) == "Receptor report 2026-12-28 02.05.json")
    }

    @Test func theFileHoldsTheReport() async throws {
        let file = try await folder.create(events, at: date, zone: .gmt)
        defer { try? FileManager.default.removeItem(at: folder.url) }
        #expect(file.url.lastPathComponent == "Receptor report 2026-12-27 15.05.json")
        #expect(try String(contentsOf: file.url, encoding: .utf8) == DiagnosticsText.report(events))
    }

    @Test func deletingOneReportLeavesAnotherMadeInTheSameMinute() async throws {
        let first = try await folder.create(events, at: date, zone: .gmt)
        let second = try await folder.create(events, at: date, zone: .gmt)
        defer { try? FileManager.default.removeItem(at: folder.url) }
        try folder.delete(first)
        #expect(!FileManager.default.fileExists(atPath: first.url.path(percentEncoded: false)))
        #expect(FileManager.default.fileExists(atPath: second.url.path(percentEncoded: false)))
    }

    @Test func leftoversAreRemovedAndAnEmptyStartIsFine() async throws {
        try folder.deletePreviousLaunches()
        _ = try await folder.create(events, at: date, zone: .gmt)
        #expect(isThere)
        defer { try? FileManager.default.removeItem(at: folder.url) }
        try ReportFolder(url: folder.url).deletePreviousLaunches()
        #expect(try FileManager.default.contentsOfDirectory(atPath: folder.url.path(percentEncoded: false)).isEmpty)
    }

    @Test func delayedStartupCleanupPreservesCurrentReports() async throws {
        let old = try await folder.create(events, at: date, zone: .gmt)
        let launch = ReportFolder(url: folder.url)
        let current = try await launch.create(events, at: date, zone: .gmt)
        defer { try? FileManager.default.removeItem(at: folder.url) }
        try launch.deletePreviousLaunches()
        #expect(!FileManager.default.fileExists(atPath: old.url.path(percentEncoded: false)))
        #expect(FileManager.default.fileExists(atPath: current.url.path(percentEncoded: false)))
    }

    @Test func aReportThatCannotBeWrittenThrows() async throws {
        try Data().write(to: folder.url)
        defer { try? FileManager.default.removeItem(at: folder.url) }
        await #expect(throws: (any Error).self) {
            try await folder.create(events, at: date, zone: .gmt)
        }
    }
}
