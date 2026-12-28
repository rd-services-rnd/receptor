import ReceptorCore

enum ClearHistory {
    static func run(
        journal: ConnectionJournal,
        askOwner: @Sendable (String) async -> Bool
    ) async -> ConnectionJournal.ClearResult {
        await journal.clear { await askOwner(DiagnosticsText.history) }
    }

    static func notice(_ result: ConnectionJournal.ClearResult) -> String? {
        switch result {
        case .cleared: DiagnosticsText.cleared
        case .notApproved: nil
        case .writeFailed: DiagnosticsText.clearFailed
        }
    }
}
