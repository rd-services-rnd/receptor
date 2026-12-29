import XCTest

final class NotificationTapUITests: XCTestCase {
    private static let noticeWords = "Answer within a minute"
    private static let command = "receptor files list"
    private static let settleSeconds: Duration = .seconds(3)

    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testTappingARequestNoticeShowsTheRequest() async throws {
        let (tour, agent) = try SavedAgent.launch(self)
        XCUIDevice.shared.press(.home)
        let asking = Task.detached { try? await agent.run(Self.command) }

        requireNotice().tap()

        tour.requireShown(ScreenIds.request)
        try await requireStaysOpen(tour)
        tour.snap("request-from-notice")
        tour.tap(ScreenIds.requestDecline)
        _ = await asking.value
    }

    @MainActor
    func testTappingARequestNoticeOpensReceptorWhenItWasClosed() async throws {
        let (tour, agent) = try SavedAgent.launch(self)
        XCUIDevice.shared.press(.home)
        let asking = Task.detached { try? await agent.run(Self.command) }
        let notice = requireNotice()
        tour.app.terminate()
        _ = await asking.value

        notice.tap()

        XCTAssertTrue(tour.app.wait(for: .runningForeground, timeout: ScreenTour.timeoutSeconds))
        tour.requireShown(ScreenIds.home)
        try await requireStaysOpen(tour)
        tour.snap("home-from-notice")
    }

    @MainActor
    private func requireNotice() -> XCUIElement {
        let notice = ScreenTour.springboard.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", Self.noticeWords))
            .firstMatch
        XCTAssertTrue(notice.waitForExistence(timeout: ScreenTour.timeoutSeconds), "no notice shown")
        return notice
    }

    @MainActor
    private func requireStaysOpen(_ tour: ScreenTour) async throws {
        try await Task.sleep(for: Self.settleSeconds)
        XCTAssertEqual(tour.app.state, .runningForeground)
    }
}
