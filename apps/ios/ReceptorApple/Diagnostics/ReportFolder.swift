import Foundation
import ReceptorCore

struct ReportFile: Identifiable, Sendable, Equatable {
    let url: URL

    var id: URL { url }
}

struct ReportFolder: Sendable {
    let url: URL
    private let launchPrefix = UUID().uuidString + "-"
    var protection: Data.WritingOptions = []

    @concurrent
    func create(_ events: [ConnectionEvent], at date: Date, zone: TimeZone) async throws -> ReportFile {
        let bytes = Data(try DiagnosticsText.report(events).utf8)
        let own = url.appending(path: launchPrefix + UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: own, withIntermediateDirectories: true)
        let file = ReportFile(url: own.appending(path: Self.buildName(at: date, zone: zone)))
        do {
            try bytes.write(to: file.url, options: [.atomic, protection])
        } catch {
            try delete(file)
            throw error
        }
        return file
    }

    func delete(_ file: ReportFile) throws {
        try FileManager.default.removeItem(at: file.url.deletingLastPathComponent())
    }

    func deletePreviousLaunches() throws {
        guard FileManager.default.fileExists(atPath: url.path(percentEncoded: false)) else { return }
        let folders = try FileManager.default.contentsOfDirectory(at: url, includingPropertiesForKeys: nil)
        for folder in folders where !folder.lastPathComponent.hasPrefix(launchPrefix) {
            try FileManager.default.removeItem(at: folder)
        }
    }

    static func buildName(at date: Date, zone: TimeZone) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = zone
        let parts = calendar.dateComponents([.year, .month, .day, .hour, .minute], from: date)
        let day = [parts.year, parts.month, parts.day].map(padded).joined(separator: "-")
        let time = [parts.hour, parts.minute].map(padded).joined(separator: ".")
        return "Receptor report \(day) \(time).json"
    }

    private static func padded(_ number: Int?) -> String {
        let text = String(number ?? 0)
        return text.count < 2 ? "0\(text)" : text
    }
}
