import XCTest

@MainActor
struct StoreStage {
    static let bundleId = "app.receptor.ios"
    static let address = URL(string: "http://127.0.0.1:8765/mcp")!
    static let moreModes = "More modes"
    static let settleSeconds: TimeInterval = 1.5
    static let chartSeconds: TimeInterval = 3
    static let weekFigures = "of sleep a day"
    static let healthPeriod = "30 days"
    static let eventNotes = "Table for two by the window"
    static let promptSeconds: TimeInterval = 3
    static let maxSwipes = 8
    static let shutterSeconds: TimeInterval = 20
    static let friday = DateComponents(weekday: 6)
    static let daysBeforeEvent = 3.0

    let tour: ScreenTour
    let agent: AgentClient
    let agentId: String
    let shutter: URL

    static func open(_ test: XCTestCase, state: String) throws -> StoreStage {
        SystemPrompts.enrolFace()
        let app = XCUIApplication(bundleIdentifier: bundleId)
        app.terminate()
        try copyState(state)
        app.launchArguments = ScreenTour.languageArguments
        app.launchEnvironment = try buildEnvironment()
        app.launch()
        SystemPrompts.allowAll(forSeconds: promptSeconds)
        let tour = ScreenTour(app: app, test: test)
        allowNotices(tour)
        return StoreStage(
            tour: tour,
            agent: AgentClient(address: address, token: try findSetting("SHOTS_TOKEN")),
            agentId: try findSetting("SHOTS_AGENT"),
            shutter: URL(fileURLWithPath: try findSetting("SHOTS_SHUTTER"))
        )
    }

    private static func allowNotices(_ tour: ScreenTour) {
        let offer = tour.element(ScreenIds.homeOfferNotices)
        guard offer.waitForExistence(timeout: settleSeconds) else {
            return
        }
        offer.tap()
        SystemPrompts.allowAll(forSeconds: promptSeconds)
        XCTAssertTrue(offer.waitForNonExistence(timeout: ScreenTour.timeoutSeconds), "Home still offers notifications")
    }

    static func buildEnvironment() throws -> [String: String] {
        ["TZ": try findSetting("SHOTS_ZONE")]
    }

    static func copyState(_ state: String) throws {
        let source = URL(fileURLWithPath: try findSetting("SHOTS_STATES")).appending(path: state)
        let storage = URL(fileURLWithPath: try findSetting("SHOTS_STORAGE"))
        for file in try FileManager.default.contentsOfDirectory(at: storage, includingPropertiesForKeys: nil) {
            try FileManager.default.removeItem(at: file)
        }
        for file in try FileManager.default.contentsOfDirectory(at: source, includingPropertiesForKeys: nil) {
            try Data(contentsOf: file).write(to: storage.appending(path: file.lastPathComponent))
        }
    }

    static func findSetting(_ name: String) throws -> String {
        try XCTUnwrap(ProcessInfo.processInfo.environment[name], "\(name) isn't set")
    }

    func findText(_ text: String) -> XCUIElement {
        tour.app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    func reveal(_ id: String) {
        let element = tour.element(id)
        for _ in 0..<Self.maxSwipes where !(element.exists && element.isHittable) {
            tour.app.swipeUp(velocity: .slow)
        }
    }

    func openAbility(_ key: String) {
        tour.tapTab(ScreenTour.abilitiesTab)
        reveal(ScreenIds.abilityRow(key))
        tour.tap(ScreenIds.abilityRow(key))
        tour.flip(ScreenIds.abilityDeviceSwitch)
    }

    func requireWeekFigures() {
        XCTAssertTrue(findText(Self.weekFigures).waitForExistence(timeout: ScreenTour.timeoutSeconds), "Home shows no steps or sleep")
    }

    func openHealthPeriod() {
        tour.tap(ScreenIds.homeHealth)
        tour.requireShown(ScreenIds.health)
        tour.app.segmentedControls.buttons[Self.healthPeriod].tap()
        tour.requireShown(ScreenIds.healthCard("steps"))
        SystemPrompts.wait(seconds: Self.chartSeconds)
    }

    func requireNotesOrMoreBelow() {
        let notes = findText(Self.eventNotes)
        let areNotesShown = notes.exists && notes.frame.maxY <= tour.element(ScreenIds.requestApprove).frame.minY
        XCTAssertTrue(areNotesShown || tour.element(ScreenIds.moreBelow).exists, "The request hides its notes")
    }

    func showEveryMode() {
        tour.requireText(Self.moreModes)
        tour.app.staticTexts[Self.moreModes].tap()
    }

    func shoot(_ name: String) throws {
        SystemPrompts.wait(seconds: Self.settleSeconds)
        let request = shutter.appending(path: name)
        try Data().write(to: request)
        let deadline = Date().addingTimeInterval(Self.shutterSeconds)
        while FileManager.default.fileExists(atPath: request.path), Date() < deadline {
            SystemPrompts.wait(seconds: 0.1)
        }
        XCTAssertFalse(FileManager.default.fileExists(atPath: request.path), "\(name) wasn't taken")
    }

    static func buildEventCommand() throws -> String {
        let soonest = Date().addingTimeInterval(daysBeforeEvent * 86_400)
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = .gmt
        let date = try XCTUnwrap(calendar.nextDate(after: soonest, matching: friday, matchingPolicy: .nextTime))
        let day = date.formatted(.iso8601.year().month().day())
        return "receptor calendar add --title 'Lunch with Avery' --start \(day)T12:30 --end \(day)T13:30 "
            + "--location 'Riverside Café' --notes '\(eventNotes)'"
    }

    func shootRequest(_ name: String) throws {
        try agent.waitUntilReady()
        let pending = agent.begin(try Self.buildEventCommand())
        tour.requireShown(ScreenIds.request)
        try shoot(name)
        requireNotesOrMoreBelow()
        tour.tap(ScreenIds.requestDecline)
        XCTAssertFalse(try pending.waitForReply().isOk)
    }
}
