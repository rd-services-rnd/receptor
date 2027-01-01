import XCTest

final class HealthStageTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testSeedTheHistory() throws {
        Seeder(test: self, environment: try StoreStage.buildEnvironment()).seed()
    }

    @MainActor
    func testShareTheHistory() throws {
        let stage = try StoreStage.open(self, state: "start")
        let tour = stage.tour
        stage.openAbility(ScreenTour.healthKey)
        tour.tap(ScreenIds.healthContinue)
        let sheet = HealthSheet(host: tour.app, test: self)
        XCTAssertTrue(SystemPrompts.matchFace(until: { sheet.isShown }), "Apple's Health sheet didn't open")
        let deviceSwitch = tour.app.switches[ScreenIds.abilityDeviceSwitch]
        sheet.allowEverything(until: { deviceSwitch.exists && deviceSwitch.isHittable && deviceSwitch.value as? String == "1" })
    }
}
