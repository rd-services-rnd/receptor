import XCTest

final class FullScreenAppsTests: XCTestCase {
    @MainActor
    func testUseFullScreenApps() {
        let settings = XCUIApplication(bundleIdentifier: "com.apple.Preferences")
        settings.launchArguments = ScreenTour.languageArguments
        settings.launch()
        let row = settings.staticTexts["Multitasking & Gestures"]
        for _ in 0..<6 where !(row.exists && row.isHittable) {
            settings.collectionViews.firstMatch.swipeUp()
        }
        row.tap()
        let choice = settings.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "Full-Screen Apps")).firstMatch
        XCTAssertTrue(choice.waitForExistence(timeout: ScreenTour.timeoutSeconds), settings.debugDescription)
        choice.tap()
        SystemPrompts.wait(seconds: 2)
        settings.terminate()
    }
}
