import Foundation
import Observation

@MainActor
@Observable
final class SharingConsent {
    enum Choice: String {
        case allow
        case deny
    }

    private let url: URL
    private(set) var choice: Choice?
    private(set) var saveFailed = false

    init(folder: StorageFolder) {
        url = folder.fileUrl(.sharing)
        choice = Self.read(url)
    }

    nonisolated func refusal() -> String? {
        Self.read(url) == .allow ? nil : "Data sharing with AI is off."
    }

    private nonisolated static func read(_ url: URL) -> Choice? {
        guard FileManager.default.fileExists(atPath: url.path) else { return nil }
        do {
            return Choice(rawValue: try String(contentsOf: url, encoding: .utf8))
        } catch {
            AppLog.record(.sharingReadFailed)
            return nil
        }
    }

    func save(_ answer: Choice) {
        do {
            try Data(answer.rawValue.utf8).write(to: url, options: [.atomic, StorageNames.dataWriteProtection])
            choice = answer
            saveFailed = false
        } catch {
            AppLog.record(.sharingWriteFailed)
            saveFailed = true
        }
    }
}
