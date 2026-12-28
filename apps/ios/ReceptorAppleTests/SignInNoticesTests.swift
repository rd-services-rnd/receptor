import Testing
@testable import Receptor

@MainActor
struct SignInNoticesTests {
    @Test func theNotificationsLineShowsOnlyBeforeIosHasAsked() {
        #expect(SignInConnectedView.findNoticesLine(.notAsked) == SignInConnectedView.noticesLine)
        #expect(SignInConnectedView.findNoticesLine(.allowed) == nil)
        #expect(SignInConnectedView.findNoticesLine(.refused) == nil)
        #expect(SignInConnectedView.findNoticesLine(nil) == nil)
    }

    @Test func iosIsNotAskedAboutNotificationsOverTheWelcome() {
        #expect(!RequestNotifier.shouldAskOnOpening(hasAgents: true, isWelcomeShown: true))
        #expect(RequestNotifier.shouldAskOnOpening(hasAgents: true, isWelcomeShown: false))
        #expect(!RequestNotifier.shouldAskOnOpening(hasAgents: false, isWelcomeShown: false))
    }
}
