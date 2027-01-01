import XCTest

final class StoreShotsTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testSharingShot() throws {
        let stage = try StoreStage.open(self, state: "share")
        stage.openAbility("calendar")
        stage.tour.requireShown(ScreenIds.shareAbility)
        stage.tour.flip(ScreenIds.shareAgent(stage.agentId))
        try stage.shoot("2-share")
    }

    @MainActor
    func testHomeShots() throws {
        let stage = try StoreStage.open(self, state: "home")
        let tour = stage.tour
        tour.requireShown(ScreenIds.homeState)
        stage.requireWeekFigures()
        try stage.shoot("1-home")
        tour.tap(ScreenIds.homePause)
        tour.requireShown(ScreenIds.pauseChooser)
        try stage.shoot("7-pause")
        tour.tap(ScreenIds.pauseCancel)
        XCTAssertTrue(tour.element(ScreenIds.pauseChooser).waitForNonExistence(timeout: ScreenTour.timeoutSeconds))
        try stage.shootRequest("5-approval")
    }

    @MainActor
    func testHealthShot() throws {
        let stage = try StoreStage.open(self, state: "home")
        stage.openHealthPeriod()
        try stage.shoot("3-health")
    }

    @MainActor
    func testTabShots() throws {
        let stage = try StoreStage.open(self, state: "activity")
        let tour = stage.tour
        tour.tapTab(ScreenTour.activityTab)
        tour.requireShown(ScreenIds.activity)
        try stage.shoot("6-activity")
        tour.tapTab(ScreenTour.homeTab)
        tour.tap(ScreenIds.agentRow(stage.agentId))
        tour.tap(ScreenIds.agentMode)
        tour.requireShown(ScreenIds.modePicker)
        tour.requireText("Ask me first")
        try stage.shoot("4-mode")
    }
}
