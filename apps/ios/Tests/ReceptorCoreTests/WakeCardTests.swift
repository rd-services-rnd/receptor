import Foundation
import Testing
@testable import ReceptorCore

struct WakeCardTests {
    private static let sentAtMs: Int64 = 1_000_000
    private static let nowMs = sentAtMs + 2_000
    private static let freshUntilMs = nowMs + 27_000

    private func buildStart(_ wakeId: String = "a1") throws -> WakeStart {
        try #require(WakeStart.parse(wakeId: wakeId, sentAtMs: Self.sentAtMs, deadlineMs: Self.sentAtMs + 20_000))
    }

    private func start(
        _ deck: inout WakeCardDeck, _ cardId: String, place: WakeCardPlace = .background,
        freshUntilMs: Int64 = freshUntilMs, atMs: Int64 = nowMs
    ) throws -> (WakeCardDeck.Start, [WakeCardAction]) {
        deck.start(try buildStart(), cardId: cardId, place: place, freshUntilMs: freshUntilMs, atMs: atMs)
    }

    private func isEqual(_ left: (WakeCardDeck.Start, [WakeCardAction]), _ right: (WakeCardDeck.Start, [WakeCardAction])) -> Bool {
        left.0 == right.0 && left.1 == right.1
    }

    @Test func aStartIsReadOnlyWithAUsableIdAndTimes() throws {
        let start = try buildStart()
        #expect(start.signal == PushWakeSignal(wakeId: "a1", kind: .activity, deadlineMs: Self.sentAtMs + 20_000))
        #expect(!start.isLate(atMs: Self.sentAtMs + 20_000))
        #expect(start.isLate(atMs: Self.sentAtMs + 20_001))
        #expect(WakeStart.parse(wakeId: "a b", sentAtMs: 1, deadlineMs: 2) == nil)
        #expect(WakeStart.parse(wakeId: "", sentAtMs: 1, deadlineMs: 2) == nil)
        #expect(WakeStart.parse(wakeId: "a", sentAtMs: 0, deadlineMs: 2) == nil)
        #expect(WakeStart.parse(wakeId: "a", sentAtMs: 2, deadlineMs: 2) == nil)
    }

    @Test func aLateStartWakesNothingAndItsCardGoesAtOnce() throws {
        var deck = WakeCardDeck()
        let late = try start(&deck, "one", atMs: Self.sentAtMs + 20_001)
        #expect(isEqual(late, (.late, [.end(cardId: "one", last: nil, removeAtMs: nil)])))
        #expect(deck.use(agentName: "Sample", ability: nil).isEmpty)
    }

    @Test func theSameCardIsHandledOnce() throws {
        var deck = WakeCardDeck()
        #expect(isEqual(try start(&deck, "one"), (.wake, [.show(cardId: "one", state: .connecting, staleAtMs: Self.freshUntilMs)])))
        #expect(isEqual(try start(&deck, "one"), (.repeated, [])))
    }

    @Test(arguments: [WakeCardPlace.inFront, .paused])
    func noCardStaysWhenReceptorIsOpenOrPaused(place: WakeCardPlace) throws {
        var deck = WakeCardDeck()
        #expect(isEqual(try start(&deck, "one", place: place), (.wake, [.end(cardId: "one", last: nil, removeAtMs: nil)])))
        #expect(deck.use(agentName: "Sample", ability: nil).isEmpty)
        #expect(deck.finish(cardId: "one", outcome: .paused, atMs: Self.nowMs).isEmpty)
    }

    @Test func aSecondStartReplacesTheFirstCardAndKeepsWhatItSaid() throws {
        var deck = WakeCardDeck()
        _ = try start(&deck, "one")
        let state = WakeCardState.using(agentName: "Sample", ability: .calendar)
        #expect(deck.use(agentName: "Sample", ability: .calendar) == [
            .show(cardId: "one", state: state, staleAtMs: Self.freshUntilMs),
        ])
        #expect(isEqual(try start(&deck, "two"), (.wake, [
            .end(cardId: "one", last: nil, removeAtMs: nil),
            .show(cardId: "two", state: state, staleAtMs: Self.freshUntilMs),
        ])))
        #expect(deck.finish(cardId: "one", outcome: .served, atMs: Self.nowMs).isEmpty)
        #expect(deck.finish(cardId: "two", outcome: .served, atMs: Self.nowMs) == [.end(cardId: "two", last: nil, removeAtMs: nil)])
    }

    @Test func aCardGoesOutOfDateOnlyWhenTheLongestHoldEnds() throws {
        var deck = WakeCardDeck()
        _ = try start(&deck, "one", freshUntilMs: Self.freshUntilMs)
        let second = try start(&deck, "two", freshUntilMs: Self.freshUntilMs - 9_000)
        #expect(second.1.last == .show(cardId: "two", state: .connecting, staleAtMs: Self.freshUntilMs))
    }

    @Test func anAbilityStaysUntilTheSameAppUsesAnotherOne() throws {
        var deck = WakeCardDeck()
        _ = try start(&deck, "one")
        #expect(deck.use(agentName: "Sample", ability: nil).count == 1)
        #expect(deck.use(agentName: "Sample", ability: .photos).count == 1)
        #expect(deck.use(agentName: "Sample", ability: nil).isEmpty)
        #expect(deck.use(agentName: "Other", ability: nil) == [
            .show(cardId: "one", state: .using(agentName: "Other", ability: nil), staleAtMs: Self.freshUntilMs),
        ])
    }

    @Test func aPopUpShowsTheCardAgainEvenWhenItsWordsAreTheSame() throws {
        var deck = WakeCardDeck()
        #expect(!deck.isShown)
        #expect(deck.use(agentName: "Sample", ability: .calendar, isPopUp: true).isEmpty)
        _ = try start(&deck, "one")
        #expect(deck.isShown)
        _ = deck.use(agentName: "Sample", ability: .calendar)
        #expect(deck.use(agentName: "Sample", ability: .calendar, isPopUp: true) == [
            .show(
                cardId: "one", state: .using(agentName: "Sample", ability: .calendar), staleAtMs: Self.freshUntilMs, isPopUp: true
            ),
        ])
        _ = deck.clear()
        #expect(!deck.isShown)
    }

    @Test(arguments: [PushWakeOutcome.served, .idle, .noData, .paused, .retired])
    func aFinishedConnectionTakesItsCardDown(outcome: PushWakeOutcome) throws {
        var deck = WakeCardDeck()
        _ = try start(&deck, "one")
        #expect(deck.finish(cardId: "one", outcome: outcome, atMs: Self.nowMs) == [.end(cardId: "one", last: nil, removeAtMs: nil)])
    }

    @Test(arguments: [PushWakeOutcome?.none, .failed])
    func aCardStaysAMinuteWhenTheConnectionNeverOpened(outcome: PushWakeOutcome?) throws {
        var deck = WakeCardDeck()
        _ = try start(&deck, "one")
        #expect(deck.finish(cardId: "one", outcome: outcome, atMs: Self.nowMs) == [
            .end(cardId: "one", last: .missed, removeAtMs: Self.nowMs + 60_000),
        ])
        _ = try start(&deck, "two")
        _ = deck.use(agentName: "Sample", ability: nil)
        #expect(deck.finish(cardId: "two", outcome: outcome, atMs: Self.nowMs) == [.end(cardId: "two", last: nil, removeAtMs: nil)])
    }

    @Test func pausingOrOpeningReceptorTakesTheCardDownOnce() throws {
        var deck = WakeCardDeck()
        _ = try start(&deck, "one")
        #expect(deck.clear() == [.end(cardId: "one", last: nil, removeAtMs: nil)])
        #expect(deck.clear().isEmpty)
        #expect(deck.finish(cardId: "one", outcome: .served, atMs: Self.nowMs).isEmpty)
    }

    @Test func theCardNamesTheAppAndAbilityAndNothingElse() {
        func build(_ state: WakeCardState, isStale: Bool = false) -> WakeCardText {
            .build(state, isStale: isStale, deviceName: "iPhone")
        }
        let using = WakeCardState.using(agentName: "Sample", ability: .calendar)
        #expect(build(using) == WakeCardText(title: "Sample is using this iPhone", ability: .calendar, hint: nil))
        #expect(build(.using(agentName: nil, ability: nil)).title == "An AI app is using this iPhone")
        let waiting = WakeCardText(title: "An AI app is waiting", ability: nil, hint: "Open Receptor to connect")
        #expect(build(.connecting) == waiting)
        let missed = WakeCardText(title: "An AI app tried to reach this iPhone", ability: nil, hint: "Open Receptor, then ask again")
        #expect(build(.missed) == missed)
        #expect(build(.connecting, isStale: true) == missed)
        #expect(build(using, isStale: true) == missed)
    }

    @Test func aLongOrBrokenNameIsShownOnOneShortLine() {
        #expect(WakeCardState.using(agentName: " A\n  b ", ability: nil).agentName == "A b")
        #expect(WakeCardState.using(agentName: " \n", ability: nil).agentName == nil)
        let long = WakeCardState.using(agentName: String(repeating: "n", count: 200), ability: nil).agentName
        #expect(long == String(repeating: "n", count: 39) + "…")
    }

    @Test func theStateTheRelaySendsOpensAsConnecting() throws {
        let state = try JSONDecoder().decode(WakeCardState.self, from: Data(#"{"phase":"connecting"}"#.utf8))
        #expect(state == .connecting)
    }
}
