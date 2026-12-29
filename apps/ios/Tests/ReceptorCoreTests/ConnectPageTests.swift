import Testing
@testable import ReceptorCore

@Suite struct ConnectPageTests {
    private static let url = "https://gw.example.org/mcp"
    private static let linked = HostedAddressProgress.ready(url: url, isLinked: true, problem: nil)

    private static func decide(
        _ progress: HostedAddressProgress,
        app: ConnectApp? = nil,
        startsWithSignIn: Bool = false,
        isSharingAllowed: Bool = true
    ) -> ConnectPage {
        .decide(progress: progress, app: app, startsWithSignIn: startsWithSignIn, isSharingAllowed: isSharingAllowed)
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

    @Test(arguments: [nil, ConnectApp.claude])
    func aSignedInPhoneThatDoesNotAllowSharingIsAskedBeforeAnythingElse(app: ConnectApp?) {
        #expect(Self.decide(Self.linked, app: app, isSharingAllowed: false) == .allowSharing)
    }
}
