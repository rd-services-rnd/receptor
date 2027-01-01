import XCTest

@MainActor
struct Seeder {
    private static let timeoutSeconds: TimeInterval = 60
    private static let maxLaunches = 2

    let test: XCTestCase
    let environment: [String: String]

    func seed() {
        var outcome = SeederScreen.working
        for _ in 1...Self.maxLaunches where outcome != SeederScreen.seeded {
            outcome = launchAndAnswer()
        }
        XCTAssertEqual(outcome, SeederScreen.seeded)
    }

    private func launchAndAnswer() -> String {
        let app = XCUIApplication(bundleIdentifier: SeederScreen.bundleId)
        app.launchArguments = ScreenTour.languageArguments
        app.launchEnvironment = environment
        app.launch()
        let status = app.staticTexts[SeederScreen.status]
        let isFinished = { status.exists && status.label != SeederScreen.working }
        HealthSheet(host: app, test: test).allowEverything(until: isFinished)
        let deadline = Date().addingTimeInterval(Self.timeoutSeconds)
        while !isFinished(), Date() < deadline {
            SystemPrompts.wait(seconds: 0.3)
        }
        let outcome = status.label
        app.terminate()
        return outcome
    }
}
