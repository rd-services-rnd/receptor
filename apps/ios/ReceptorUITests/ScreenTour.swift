import XCTest

@MainActor
struct ScreenTour {
    static let timeoutSeconds: TimeInterval = 10
    static let settleSeconds: TimeInterval = 3
    static let stepsToWelcome = 4
    static let languageArguments = ["-AppleLanguages", "(en-GB)", "-AppleLocale", "en_GB"]
    static let onWord = "On"
    static let pausedWord = "Paused"
    static let pausedEntry = "Paused everything"
    static let switchEdge = CGVector(dx: 0.95, dy: 0.5)
    static let homeTab = "Home"
    static let abilitiesTab = "Abilities"
    static let activityTab = "Activity"
    static let contactsKey = "contacts"
    static let healthKey = "health"
    static let offValue = "0"

    static let springboard = XCUIApplication(bundleIdentifier: HomeScreenWidget.springboardId)

    let app: XCUIApplication
    let test: XCTestCase

    static func launch(_ test: XCTestCase) -> ScreenTour {
        let app = XCUIApplication()
        app.launchArguments += languageArguments
        app.launch()
        return ScreenTour(app: app, test: test)
    }

    func element(_ id: String) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: id).firstMatch
    }

    func requireShown(_ id: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element(id).waitForExistence(timeout: Self.timeoutSeconds), "\(id) not shown", file: file, line: line)
    }

    func requireText(_ text: String, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(app.staticTexts[text].waitForExistence(timeout: Self.timeoutSeconds), "\(text) not shown", file: file, line: line)
    }

    func tap(_ id: String, file: StaticString = #filePath, line: UInt = #line) {
        requireShown(id, file: file, line: line)
        element(id).tap()
    }

    func flip(_ id: String, file: StaticString = #filePath, line: UInt = #line) {
        requireShown(id, file: file, line: line)
        element(id).coordinate(withNormalizedOffset: Self.switchEdge).tap()
    }

    func tapTab(_ name: String) {
        let isPad = UIDevice.current.userInterfaceIdiom == .pad
        let button = isPad ? element(ScreenIds.sidebarTab(name)) : app.tabBars.buttons[name]
        XCTAssertTrue(button.waitForExistence(timeout: Self.timeoutSeconds), "\(name) tab not shown")
        button.tap()
    }

    func goBack() {
        app.navigationBars.buttons.element(boundBy: 0).tap()
    }

    func snap(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        test.add(attachment)
    }

    func openWelcome() {
        for _ in 0..<Self.stepsToWelcome where !element(ScreenIds.welcome).waitForExistence(timeout: Self.settleSeconds) {
            if element(ScreenIds.homeSetup).exists {
                tap(ScreenIds.homeSetup)
            } else {
                goBack()
            }
        }
        requireShown(ScreenIds.welcome)
    }

    func showFirstQuestion() {
        for _ in 0..<2 {
            app.scrollViews.firstMatch.swipeRight()
        }
    }

    func finishLater() {
        tap(ScreenIds.setupLater)
        requireShown(ScreenIds.home)
    }

    func skipWelcome() {
        openWelcome()
        tap(ScreenIds.welcomeHelpMeChoose)
        tap(ScreenIds.connectApp("claude"))
        finishLater()
    }
}
