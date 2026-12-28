import AppIntents
import Foundation

struct PauseReceptorIntent: LiveActivityIntent {
    static let title: LocalizedStringResource = "Pause Receptor"
    static let description = IntentDescription("Stops every agent at once.")
    static let openAppWhenRun = false

    @MainActor
    func perform() async throws -> some IntentResult & ProvidesDialog {
        try await PauseEverythingAction.perform()
        return .result(dialog: "Receptor is paused.")
    }
}

enum PauseIntentError: Error, CustomLocalizedStringResourceConvertible {
    case notPaused

    var localizedStringResource: LocalizedStringResource {
        "Receptor couldn’t pause. Open Receptor and pause it there."
    }
}
