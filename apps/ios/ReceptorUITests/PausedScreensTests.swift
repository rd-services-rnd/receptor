import XCTest

final class PausedScreensTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testPausingEverythingShowsOnHomeInSetUpAndInActivity() {
        let tour = ScreenTour.launch(self)
        tour.skipWelcome()
        tour.requireShown(ScreenIds.homeState)
        if tour.element(ScreenIds.homeState).label == ScreenTour.onWord {
            tour.tap(ScreenIds.homePause)
            tour.requireShown(ScreenIds.pauseChooser)
            tour.snap("pause-chooser")
            tour.tap(ScreenIds.pauseCancel)
            tour.flip(ScreenIds.homeToggle)
        }
        XCTAssertTrue(tour.app.staticTexts[ScreenTour.pausedWord].waitForExistence(timeout: ScreenTour.timeoutSeconds))
        tour.snap("paused")
        tour.tap(ScreenIds.homeSetup)
        tour.requireShown(ScreenIds.setupResume)
        tour.snap("setup-paused")
        tour.finishLater()
        tour.tapTab(ScreenTour.activityTab)
        tour.requireShown(ScreenIds.activity)
        let entry = tour.app.buttons.containing(NSPredicate(format: "label CONTAINS %@", ScreenTour.pausedEntry)).firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: ScreenTour.timeoutSeconds))
        entry.tap()
        tour.requireShown(ScreenIds.activityDetail)
        tour.snap("activity-detail")
    }
}
