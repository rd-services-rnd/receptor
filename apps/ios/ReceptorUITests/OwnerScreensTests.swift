import LocalAuthentication
import XCTest

final class OwnerScreensTests: XCTestCase {
    override func setUp() {
        continueAfterFailure = false
    }

    @MainActor
    func testConnectingAsksWhichAppThenSaysWhatIsSharedBeforeSigningIn() {
        let tour = ScreenTour.launch(self)
        tour.skipWelcome()
        tour.tap(ScreenIds.homeConnect)
        tour.snap("connect-apps")
        tour.tap(ScreenIds.connectApp("claude"))
        tour.requireShown(ScreenIds.addressSignIn)
        tour.requireText("Sign in to connect Claude")
        tour.requireText("What they read goes to the AI service you connect.")
        tour.snap("connect-sign-in")
        tour.tap(ScreenIds.connectBack)
        tour.requireShown(ScreenIds.connectApp("claude"))
    }

    @MainActor
    func testWelcomeStepsLeadHomeWhenSkipped() {
        let tour = ScreenTour.launch(self)
        tour.requireShown(ScreenIds.welcome)
        tour.snap("welcome")
        tour.tap(ScreenIds.welcomeGetStarted)
        tour.requireShown(ScreenIds.welcomeAbilities)
        tour.flip(ScreenIds.abilityToggle(ScreenTour.calendarKey))
        tour.snap("welcome-abilities")
        tour.tap(ScreenIds.welcomeReview)
        tour.requireShown(ScreenIds.welcomeSharing)
        tour.requireText(ScreenTour.calendarLabel)
        tour.snap("welcome-review")
        tour.goBack()
        tour.tap(ScreenIds.welcomeSkip)
        tour.requireShown(ScreenIds.home)
        tour.snap("home")
    }

    @MainActor
    func testWelcomeExplainsAppleHealthBeforeTheReview() {
        let tour = ScreenTour.launch(self)
        tour.tap(ScreenIds.welcomeGetStarted)
        tour.flip(ScreenIds.abilityToggle(ScreenTour.healthKey))
        tour.tap(ScreenIds.welcomeReview)
        tour.requireShown(ScreenIds.welcomeHealth)
        tour.snap("welcome-health")
        tour.tap(ScreenIds.healthNotNow)
        tour.requireShown(ScreenIds.welcomeAbilities)
        XCTAssertFalse(tour.element(ScreenIds.welcomeReview).isEnabled)
        tour.flip(ScreenIds.abilityToggle(ScreenTour.healthKey))
        tour.tap(ScreenIds.welcomeReview)
        tour.tap(ScreenIds.healthContinue)
        tour.requireShown(ScreenIds.welcomeSharing)
        tour.requireText(ScreenTour.healthLabel)
        tour.snap("welcome-review-health")
    }

    @MainActor
    func testFailedProofShowsItsMessageDirectlyAboveShareAndKeepsTheChoice() throws {
        try XCTSkipIf(LAContext().canEvaluatePolicy(.deviceOwnerAuthenticationWithBiometrics, error: nil), "Needs a device with no Face ID set up")
        let tour = ScreenTour.launch(self)
        tour.tap(ScreenIds.welcomeGetStarted)
        tour.requireShown(ScreenIds.welcomeAbilities)
        tour.app.swipeUp()
        tour.flip(ScreenIds.abilityToggle(ScreenTour.shortcutsKey))
        tour.tap(ScreenIds.welcomeReview)
        tour.tap(ScreenIds.welcomeShare)
        tour.requireShown(ScreenIds.welcomeProofError)
        let message = tour.element(ScreenIds.welcomeProofError).frame
        let share = tour.element(ScreenIds.welcomeShare)
        XCTAssertLessThanOrEqual(message.maxY, share.frame.minY)
        XCTAssertLessThan(share.frame.minY - message.maxY, message.height)
        XCTAssertTrue(share.isEnabled)
        tour.requireText(ScreenTour.shortcutsLabel)
        tour.snap("welcome-proof-error")
    }

    @MainActor
    func testEveryTabThenSettingsAndConnectOpen() {
        let tour = ScreenTour.launch(self)
        tour.skipWelcome()
        tour.snap("home")
        tour.tapTab(ScreenTour.abilitiesTab)
        tour.requireShown(ScreenIds.abilities)
        tour.snap("abilities")
        tour.tap(ScreenIds.abilityRow(ScreenTour.contactsKey))
        tour.requireShown(ScreenIds.abilityDetail)
        tour.requireShown(ScreenIds.abilityDeviceSwitch)
        tour.snap("ability")
        tour.tapTab(ScreenTour.activityTab)
        tour.requireShown(ScreenIds.activity)
        tour.requireShown(ScreenIds.activityWho)
        tour.snap("activity")
        tour.tapTab(ScreenTour.homeTab)
        tour.requireShown(ScreenIds.home)
        tour.tap(ScreenIds.homeSettings)
        tour.requireShown(ScreenIds.settings)
        tour.requireShown(ScreenIds.settingsVersion)
        XCTAssertFalse(tour.element(ScreenIds.settingsCopy).exists)
        tour.snap("settings")
        tour.tap(ScreenIds.settingsAddress)
        tour.requireShown(ScreenIds.address)
        XCTAssertTrue(tour.element(ScreenIds.addressSignIn).exists || tour.element(ScreenIds.addressUrl).exists)
        tour.snap("address")
        tour.goBack()
        tour.goBack()
        tour.tap(ScreenIds.homeConnect)
        tour.requireShown(ScreenIds.connect)
        XCTAssertFalse(tour.element(ScreenIds.connectWaiting).exists)
        XCTAssertFalse(tour.element(ScreenIds.connectCopy).exists)
        XCTAssertTrue(tour.element(ScreenIds.addressSignIn).exists || tour.element(ScreenIds.connectApp("claude")).exists)
        XCTAssertFalse(tour.app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "127.0.0.1")).firstMatch.exists)
        tour.snap("connect")
    }

    @MainActor
    func testTurningOnAppleHealthExplainsItFirstAndNotNowLeavesItOff() {
        let tour = ScreenTour.launch(self)
        tour.skipWelcome()
        tour.tapTab(ScreenTour.abilitiesTab)
        tour.tap(ScreenIds.abilityRow(ScreenTour.healthKey))
        tour.requireShown(ScreenIds.abilityDetail)
        tour.snap("health-ability")
        tour.flip(ScreenIds.abilityDeviceSwitch)
        tour.requireShown(ScreenIds.healthConsent)
        tour.requireShown(ScreenIds.healthContinue)
        tour.snap("health-consent")
        tour.tap(ScreenIds.healthNotNow)
        tour.requireShown(ScreenIds.abilityDeviceSwitch)
        XCTAssertTrue(tour.element(ScreenIds.healthConsent).waitForNonExistence(timeout: ScreenTour.timeoutSeconds))
        XCTAssertEqual(tour.app.switches.firstMatch.value as? String, ScreenTour.offValue)
    }

    @MainActor
    func testPauseChooserCancelsThenHomeSwitchPausesEverything() {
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
        tour.tapTab(ScreenTour.activityTab)
        tour.requireShown(ScreenIds.activity)
        let entry = tour.app.buttons.containing(NSPredicate(format: "label CONTAINS %@", ScreenTour.pausedEntry)).firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: ScreenTour.timeoutSeconds))
        entry.tap()
        tour.requireShown(ScreenIds.activityDetail)
        tour.snap("activity-detail")
    }

    @MainActor
    func testStatusWidgetShowsOnTheHomeScreen() {
        let tour = ScreenTour.launch(self)
        tour.skipWelcome()
        let widget = HomeScreenWidget(test: self)
        widget.add()
        XCTAssertTrue(widget.findWidget().waitForExistence(timeout: ScreenTour.timeoutSeconds), "Receptor widget not shown")
        tour.snap("widget")
    }
}
