import Testing
@testable import ReceptorCore

@Suite struct ConnectPageTests {
    private static let url = "https://gw.example.org/mcp"
    private static let linked = HostedAddressProgress.ready(url: url, isLinked: true, problem: nil)

    private static func decide(
        _ progress: HostedAddressProgress,
        app: ConnectApp? = nil,
        startsWithSignIn: Bool = false,
        isSharingAllowed: Bool = true,
        areNoticesUndecided: Bool = false
    ) -> ConnectPage {
        .decide(
            progress: progress,
            app: app,
            startsWithSignIn: startsWithSignIn,
            isSharingAllowed: isSharingAllowed,
            areNoticesUndecided: areNoticesUndecided
        )
    }

    @Test func theAppIsChosenBeforeSigningIn() {
        #expect(Self.decide(.signedOut(refusal: nil)) == .chooseApp)
        #expect(Self.decide(.signedOut(refusal: nil), app: .claude) == .signIn)
    }

    @Test func signingInFirstLeavesTheAppForAfterwards() {
        #expect(Self.decide(.signedOut(refusal: nil), startsWithSignIn: true) == .signIn)
        #expect(Self.decide(Self.linked, startsWithSignIn: true) == .chooseApp)
    }

    @Test(arguments: [
        HostedAddressProgress.gettingAddress,
        .failed(message: "No answer"),
        .ready(url: url, isLinked: false, problem: nil),
    ])
    func anUnfinishedSignInKeepsItsPageWithOrWithoutAnApp(progress: HostedAddressProgress) {
        #expect(Self.decide(progress) == .signIn)
        #expect(Self.decide(progress, app: .claude) == .signIn)
    }

    @Test(arguments: ConnectApp.allCases)
    func aSignedInPhoneGoesStraightToTheStepsOfTheChosenApp(app: ConnectApp) {
        #expect(Self.decide(Self.linked, app: app) == .steps(app: app, url: Self.url))
    }

    @Test(arguments: ConnectApp.allCases)
    func notificationsAreOfferedRightBeforeTheStepsOfTheChosenApp(app: ConnectApp) {
        #expect(Self.decide(Self.linked, app: app, areNoticesUndecided: true) == .offerNotices(app: app))
        #expect(Self.decide(Self.linked, areNoticesUndecided: true) == .chooseApp)
        #expect(Self.decide(Self.linked, app: app, isSharingAllowed: false, areNoticesUndecided: true) == .allowSharing)
        #expect(Self.decide(.signedOut(refusal: nil), app: app, areNoticesUndecided: true) == .signIn)
    }

    @Test func theNotificationsPageNamesTheChosenApp() {
        #expect(ConnectApp.claude.noticesLine == "Receptor will tell you when Claude is connected and when it needs your OK.")
        #expect(ConnectApp.other.noticesLine == "Receptor will tell you when your AI app is connected and when it needs your OK.")
    }

    @Test func theOwnerIsToldToComeBackOnlyWhenTheBrowserIsOnThisPhoneAndNoNotificationWill() {
        let line = "Finish in your browser, then come back to Receptor."
        #expect(ConnectApp.allCases.map { $0.findReturnLine(isOnComputer: false, areNoticesOn: false) } == [line, line, nil, nil])
        #expect(ConnectApp.claude.findReturnLine(isOnComputer: true, areNoticesOn: false) == nil)
        #expect(ConnectApp.claude.findReturnLine(isOnComputer: false, areNoticesOn: true) == nil)
    }

    @Test(arguments: [nil, ConnectApp.claude])
    func aSignedInPhoneThatDoesNotAllowSharingIsAskedBeforeAnythingElse(app: ConnectApp?) {
        #expect(Self.decide(Self.linked, app: app, isSharingAllowed: false) == .allowSharing)
    }
}
