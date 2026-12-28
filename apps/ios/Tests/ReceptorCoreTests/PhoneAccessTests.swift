import Testing
@testable import ReceptorCore

@Suite struct PhoneAccessTests {
    private static let url = "https://gateway.example/mcp"
    private static let linked = HostedAddressProgress.ready(url: url, isLinked: true, problem: nil)
    private static let unlinked = HostedAddressProgress.ready(url: url, isLinked: false, problem: nil)
    private static let problem = HostedFailureText.dns
    private static let asleep = HostedLinkState.asleep(host: "p1.example.net", isLinked: true)
    private let clock = ManualClock(nowMs: 1_000_000)

    private func follow(_ states: [HostedLinkState], from failure: LinkFailure? = nil) -> LinkFailure? {
        states.reduce(failure) { LinkFailure.find(after: $0, state: $1, nowMs: clock.nowMs()) }
    }

    @Test func aPhoneThatIsNoLongerLinkedIsUnreachable() {
        let trouble = AddressTrouble.find(progress: Self.unlinked, link: .unknown, lastingFailure: nil)
        #expect(trouble == .notLinked)
        #expect(PhoneAccess.decide(isPaused: false, trouble: trouble) == .unreachable(.notLinked))
    }

    @Test func anAddressWithALastingProblemIsUnreachableAndKeepsTheReason() {
        let progress = HostedAddressProgress.ready(url: Self.url, isLinked: true, problem: Self.problem)
        let trouble = AddressTrouble.find(progress: progress, link: .unknown, lastingFailure: Self.problem)
        #expect(PhoneAccess.decide(isPaused: false, trouble: trouble) == .unreachable(.failing(message: Self.problem)))
    }

    @Test func aPhoneStaysNotLinkedWhileItReconnects() {
        #expect(AddressTrouble.find(progress: Self.linked, link: .notLinked, lastingFailure: nil) == .notLinked)
        #expect(AddressTrouble.find(progress: Self.linked, link: .linked, lastingFailure: nil) == nil)
    }

    @Test func notLinkedIsTheReasonWhenBothApply() {
        #expect(AddressTrouble.find(progress: Self.unlinked, link: .unknown, lastingFailure: Self.problem) == .notLinked)
    }

    @Test func pausedWinsOverUnreachable() {
        for trouble in [AddressTrouble.notLinked, .failing(message: Self.problem)] {
            #expect(PhoneAccess.decide(isPaused: true, trouble: trouble) == .paused)
        }
        #expect(PhoneAccess.decide(isPaused: true, trouble: nil) == .paused)
    }

    @Test func aWorkingAddressIsOn() {
        #expect(AddressTrouble.find(progress: Self.linked, link: .unknown, lastingFailure: nil) == nil)
        #expect(PhoneAccess.decide(isPaused: false, trouble: nil) == .on)
    }

    @Test func aPhoneWithoutAnAddressHasNoAddressTrouble() {
        for progress in [HostedAddressProgress.signedOut(refusal: nil), .gettingAddress, .failed(message: Self.problem)] {
            #expect(AddressTrouble.find(progress: progress, link: .unknown, lastingFailure: Self.problem) == nil)
        }
    }

    @Test func aNormalReopenHasNoFailure() {
        #expect(follow([.off, .connecting, Self.asleep]) == nil)
    }

    @Test func aFailureTheFirstRetryMendsIsForgottenBeforeItLasts() throws {
        let failure = try #require(follow([.failed(message: Self.problem)]))
        #expect(failure.toGraceLeftMs(nowMs: clock.nowMs()) == LinkFailure.graceMs)
        clock.set(clock.nowMs() + HostedLink.initialBackoffMs)
        #expect(failure.toGraceLeftMs(nowMs: clock.nowMs()) > 0)
        #expect(follow([.connecting, Self.asleep], from: failure) == nil)
    }

    @Test func aFailureThatRetriesDoNotMendLastsWithItsLatestReason() throws {
        let first = try #require(follow([.failed(message: Self.problem)]))
        clock.set(clock.nowMs() + LinkFailure.graceMs)
        let later = follow([.connecting, .off, .connecting, .failed(message: HostedFailureText.timeout)], from: first)
        #expect(later == LinkFailure(message: HostedFailureText.timeout, sinceMs: first.sinceMs))
        #expect(later?.toGraceLeftMs(nowMs: clock.nowMs()) == 0)
    }

    @Test func theGraceNeverGrowsWhenTheClockMovesBack() {
        let failure = LinkFailure(message: Self.problem, sinceMs: clock.nowMs())
        #expect(failure.toGraceLeftMs(nowMs: clock.nowMs() - 60_000) == LinkFailure.graceMs)
    }
}
