import ReceptorCore

@MainActor
enum AppRunTime {
    private static var launchedAt: ContinuousClock.Instant?

    static var wasAppRunning: Bool? {
        launchedAt.map { PushReceipt.wasAppRunning(launchedAgoMs: $0.elapsedMs) }
    }

    static func recordLaunch() {
        launchedAt = .now
    }
}
