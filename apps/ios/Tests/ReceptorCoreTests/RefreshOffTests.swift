import Testing
@testable import ReceptorCore

@Suite struct RefreshOffTests {
    private func isShown(
        _ refresh: BackgroundRefresh = .off,
        isLowPowerOn: Bool = false,
        link: LinkReading = .linked,
        canTell: Bool = true
    ) -> Bool {
        ProblemFacts(link: link, signedOut: [], accessOff: [], isLowPowerOn: isLowPowerOn, backgroundRefresh: refresh)
            .shouldShowRefreshOff(canTell: canTell)
    }

    @Test(arguments: [(BackgroundRefresh.on, false), (.off, true), (.restricted, false)])
    func theCardShowsOnlyWhenTheOwnerCanTurnTheSettingOn(refresh: BackgroundRefresh, expected: Bool) {
        #expect(isShown(refresh) == expected)
    }

    @Test(arguments: BackgroundRefresh.allCases)
    func lowPowerModeShowsNoCardWhateverIosReports(refresh: BackgroundRefresh) {
        #expect(!isShown(refresh, isLowPowerOn: true))
    }

    @Test func nothingShowsWhenTheOwnerIsNotToBeTold() {
        #expect(!isShown(canTell: false))
    }

    @Test(arguments: [(LinkReading.linked, true), (.unknown, true), (.notLinked, false), (.noAddress, false)])
    func aPhoneAgentsCannotReachAnywayHasNoCard(link: LinkReading, expected: Bool) {
        #expect(isShown(link: link) == expected)
    }

    @Test func theSettingIsNotAProblemToNotify() {
        #expect(ProblemFacts(link: .linked, signedOut: [], accessOff: [], isLowPowerOn: true, backgroundRefresh: .off).problems.isEmpty)
    }

    @Test func theReadingsAreKeptWithTheStoredFacts() {
        let facts = ProblemFacts(link: .linked, signedOut: [], accessOff: [], isLowPowerOn: true, backgroundRefresh: .off)
        #expect(facts.with(ProblemsFile(record: .empty, activityCheck: nil, usagePause: nil), nowMs: 1) == facts)
    }

    @Test(arguments: [(true, false, true), (true, true, false), (false, false, false), (false, true, false)])
    func problemsAreToldOnlyAfterTheWelcomeAndWhileNotPaused(hasFinishedWelcome: Bool, isPaused: Bool, canTell: Bool) {
        let state = OwnerState(
            hasFinishedWelcome: hasFinishedWelcome,
            pause: isPaused ? .paused(atMs: 1) : .on,
            deviceAbilities: [],
            agents: [:]
        )
        #expect(state.canTellProblems == canTell)
    }
}
