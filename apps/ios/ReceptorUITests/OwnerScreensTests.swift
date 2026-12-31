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
        tour.requireShown(ScreenIds.addressSharing)
        tour.snap("connect-sign-in")
        tour.goBack()
        tour.requireShown(ScreenIds.connectApp("claude"))
    }

    @MainActor
    func testEveryQuestionLeadsToChoosingAnAppAndBackKeepsIt() {
        let tour = ScreenTour.launch(self)
        tour.openWelcome()
        tour.showFirstQuestion()
        for question in 1...3 {
            tour.snap("welcome-\(question)")
            tour.tap(ScreenIds.welcomeStart)
            tour.requireShown(ScreenIds.connectApp("claude"))
            tour.goBack()
            tour.requireShown(ScreenIds.welcome)
            tour.app.scrollViews.firstMatch.swipeLeft()
        }
    }

    @MainActor
    func testEverythingItCanDoIsAListToLookAt() {
        let tour = ScreenTour.launch(self)
        tour.openWelcome()
        tour.tap(ScreenIds.welcomeShowAbilities)
        tour.requireShown(ScreenIds.welcomeAbilities)
        XCTAssertEqual(tour.element(ScreenIds.welcomeAbilities).switches.count, 0)
        tour.snap("welcome-abilities")
        tour.goBack()
        tour.requireShown(ScreenIds.welcome)
    }

    @MainActor
    func testSigningInFromTheWelcomeShowsWhatIsSharedFirst() {
        let tour = ScreenTour.launch(self)
        tour.openWelcome()
        tour.tap(ScreenIds.welcomeSignIn)
        tour.requireShown(ScreenIds.addressSignIn)
        tour.requireShown(ScreenIds.addressSharing)
        tour.snap("welcome-sign-in")
        tour.goBack()
        tour.requireShown(ScreenIds.welcome)
    }

    @MainActor
    func testHomeKeepsTheQuestionAndContinuesAtSigningIn() {
        let tour = ScreenTour.launch(self)
        tour.openWelcome()
        tour.showFirstQuestion()
        tour.tap(ScreenIds.welcomeStart)
        tour.tap(ScreenIds.connectApp("claude"))
        tour.finishLater()
        tour.requireText("Finish connecting Claude")
        tour.snap("home-card")
        tour.requireText("“What’s on my calendar this month?”")
        tour.tap(ScreenIds.homeSetup)
        tour.requireText("Sign in to connect Claude")
        tour.snap("home-continue")
        tour.goBack()
        tour.requireShown(ScreenIds.connectApp("claude"))
        tour.goBack()
        tour.requireShown(ScreenIds.welcome)
        tour.goBack()
        tour.requireShown(ScreenIds.home)
        tour.requireText("Finish setting up")
    }

    @MainActor
    func testSetUpContinuesAtTheChosenAppAfterReceptorIsClosed() {
        let first = ScreenTour.launch(self)
        first.openWelcome()
        first.tap(ScreenIds.welcomeStart)
        first.tap(ScreenIds.connectApp("claude"))
        first.requireShown(ScreenIds.addressSignIn)
        first.app.terminate()
        let second = ScreenTour.launch(self)
        second.requireText("Sign in to connect Claude")
        XCTAssertFalse(second.element(ScreenIds.welcome).exists)
        second.finishLater()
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
    func testStatusWidgetShowsOnTheHomeScreen() {
        let tour = ScreenTour.launch(self)
        tour.skipWelcome()
        let widget = HomeScreenWidget(test: self)
        widget.add()
        XCTAssertTrue(widget.findWidget().waitForExistence(timeout: ScreenTour.timeoutSeconds), "Receptor widget not shown")
        tour.snap("widget")
    }
}
