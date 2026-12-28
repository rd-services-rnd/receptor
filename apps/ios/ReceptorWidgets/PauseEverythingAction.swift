enum PauseEverythingAction {
    @MainActor
    static func perform() async throws {
        AppLog.record(.pauseIntentOutsideApp)
        throw PauseIntentError.notPaused
    }
}
