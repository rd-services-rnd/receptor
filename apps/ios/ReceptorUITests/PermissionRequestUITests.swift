import XCTest

final class PermissionRequestUITests: XCTestCase {
    private static let ask = "receptor perms request calendar reminders --why \"to plan your week\""

    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testAnAgentAskingForAbilitiesLeavesThemOffUntilAnswered() async throws {
        let (tour, agent) = try SavedAgent.launch(self)

        let asked = try await agent.run(Self.ask)

        XCTAssertTrue(asked.contains("waiting"), asked)
        tour.requireShown(ScreenIds.permissionRequestBanner)
        tour.snap("home-permission-request")
        tour.tap(ScreenIds.permissionRequestReview)
        tour.requireShown(ScreenIds.permissionRequest)
        XCTAssertFalse(tour.element(ScreenIds.permissionRequestShare).isEnabled)
        tour.snap("permission-request")
        tour.tap(ScreenIds.permissionRequestDecline)
        XCTAssertTrue(tour.element(ScreenIds.permissionRequestBanner).waitForNonExistence(timeout: ScreenTour.timeoutSeconds))
        let askedAgain = try await agent.run(Self.ask)
        XCTAssertTrue(askedAgain.contains("Carry on without it, and don't ask again for an hour."), askedAgain)
    }
}
