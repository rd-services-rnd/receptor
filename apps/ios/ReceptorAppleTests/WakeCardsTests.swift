import ActivityKit
import Foundation
import ReceptorCore
import Synchronization
import Testing
@testable import Receptor

private actor RecordingScreen: WakeCardScreen {
    private(set) var actions: [WakeCardAction] = []

    func perform(_ action: WakeCardAction) {
        actions.append(action)
    }
}

@MainActor
@Suite(.serialized)
struct WakeCardsTests {
    private final class Lookups {
        var count = 0
    }

    private let nowMs: Int64 = 1_000_000
    private let screen = RecordingScreen()
    private let lookups = Lookups()

    private func buildWake(onLookup: @escaping @MainActor () async -> Void = {}) -> PushWake {
        PushWake(
            findAddress: { [lookups] _, _ in
                lookups.count += 1
                await onLookup()
                return nil
            },
            enrolAddress: { _, _, _ in nil }
        )
    }

    @Test func aBlockedStartRemovesTheCardWithoutLookingUpThePhone() async {
        let wake = PushWake(
            isBlocked: { true },
            findAddress: { _, _ in
                Issue.record("Unexpected address lookup")
                return nil
            },
            enrolAddress: { _, _, _ in nil }
        )
        await buildCards(wake).handleStart(buildCard("one"))
        let actions = await screen.actions
        #expect(actions == [.end(cardId: "one", last: nil, removeAtMs: nil)])
    }

    private func buildCards(_ wake: PushWake, isPaused: Bool = false) -> WakeCards {
        WakeCards(
            wake: wake, screen: screen, clock: FixedClock(nowValueMs: nowMs),
            buildHold: { BackgroundGrace(record: ConnectionLog.shared.record, findTimeLeftMs: { 27_500 }) },
            buildCardHold: { BackgroundGrace(endMarginMs: 0, findTimeLeftMs: { 27_500 }) },
            isPaused: { isPaused }, isInFront: { false }
        )
    }

    private func buildCard(_ cardId: String, wakeId: String = "w1", deadlineInMs: Int64 = 18_000) -> StartedCard {
        StartedCard(cardId: cardId, wakeId: wakeId, sentAtMs: nowMs - 2_000, deadlineMs: nowMs + deadlineInMs)
    }

    private func buildId() -> String {
        UUID().uuidString.replacing("-", with: "").lowercased()
    }

    private func waitForReceipts(_ wakeId: String) async throws -> [PushReceipt] {
        for _ in 0..<100 where await listReceipts(wakeId).isEmpty { try await Task.sleep(for: .milliseconds(20)) }
        return await listReceipts(wakeId)
    }

    private func listReceipts(_ wakeId: String) async -> [PushReceipt] {
        await ConnectionLog.shared.journal.snapshot().compactMap { line in
            guard case .wakeChanged(.pushReceived, _, _, let push?) = line.event, push.wakeId?.value == wakeId else { return nil }
            return push
        }
    }

    @Test func aLateStartEndsItsCardAndLooksForNothing() async {
        await buildCards(buildWake()).handleStart(buildCard("one", deadlineInMs: -1))

        #expect(lookups.count == 0)
        #expect(await screen.actions == [.end(cardId: "one", last: nil, removeAtMs: nil)])
    }

    @Test func aStartGoesThroughTheWakePathAndThenItsCardEnds() async {
        await buildCards(buildWake()).handleStart(buildCard("one"))

        #expect(lookups.count == 1)
        #expect(await screen.actions == [
            .show(cardId: "one", state: .connecting, staleAtMs: nowMs + 27_500),
            .end(cardId: "one", last: nil, removeAtMs: nil),
        ])
    }

    @Test func theCardNamesTheAppWhileItsWakeIsAnswered() async {
        let holder = CardsHolder()
        let wake = buildWake { await holder.cards?.showUse(agentName: "Sample", ability: .calendar) }
        let cards = buildCards(wake)
        holder.cards = cards
        await cards.handleStart(buildCard("one"))

        #expect(await screen.actions == [
            .show(cardId: "one", state: .connecting, staleAtMs: nowMs + 27_500),
            .show(cardId: "one", state: .using(agentName: "Sample", ability: .calendar), staleAtMs: nowMs + 27_500),
            .end(cardId: "one", last: nil, removeAtMs: nil),
        ])
    }

    @Test func aPopUpGoesToTheCardThatIsShownAndNowhereElse() async {
        let holder = CardsHolder()
        let wake = buildWake {
            #expect(holder.cards?.isShown == true)
            await holder.cards?.showUse(agentName: "Sample", ability: .calendar, isPopUp: true)
        }
        let cards = buildCards(wake)
        holder.cards = cards
        await cards.showUse(agentName: "Sample", ability: .calendar, isPopUp: true)
        #expect(await screen.actions.isEmpty)
        await cards.handleStart(buildCard("one"))

        #expect(!cards.isShown)
        #expect(await screen.actions.contains(
            .show(cardId: "one", state: .using(agentName: "Sample", ability: .calendar), staleAtMs: nowMs + 27_500, isPopUp: true)
        ))
    }

    @Test func aPausedReceptorStillAnswersButShowsNoCard() async {
        await buildCards(buildWake(), isPaused: true).handleStart(buildCard("one"))

        #expect(lookups.count == 1)
        #expect(await screen.actions == [.end(cardId: "one", last: nil, removeAtMs: nil)])
    }

    @Test func pausingDuringAWakeTakesTheCardDownStraightAway() async {
        let holder = CardsHolder()
        let wake = buildWake { [screen] in
            await holder.cards?.clear()
            #expect(await screen.actions.count == 2)
        }
        let cards = buildCards(wake)
        holder.cards = cards
        await cards.handleStart(buildCard("one"))

        #expect(await screen.actions == [
            .show(cardId: "one", state: .connecting, staleAtMs: nowMs + 27_500),
            .end(cardId: "one", last: nil, removeAtMs: nil),
        ])
    }

    @Test func anUnreadableStartOnlyEndsItsCard() async {
        await buildCards(buildWake()).handleStart(buildCard("one", wakeId: "not an id"))

        #expect(lookups.count == 0)
        #expect(await screen.actions == [.end(cardId: "one", last: nil, removeAtMs: nil)])
    }

    @Test func aStartIsWrittenToTheHistoryAsAThirdKindOfWake() async throws {
        let wakeId = buildId()
        await buildCards(buildWake()).handleStart(buildCard("one", wakeId: wakeId))

        let receipt = try #require(try await waitForReceipts(wakeId).first)
        #expect(receipt.pushKind == .activity)
        #expect(receipt.sentAtMs == nowMs - 2_000)
    }

    @Test func aStartIsHeldForTheTimeIosReportsAndTheHistorySaysHowLong() async {
        let recorded = Mutex<[ConnectionEvent.Kind]>([])
        let cards = WakeCards(
            wake: buildWake(), screen: screen, clock: FixedClock(nowValueMs: nowMs),
            buildHold: {
                BackgroundGrace(record: { event in recorded.withLock { $0.append(event) } }, findTimeLeftMs: { 41_000 })
            },
            isPaused: { false }, isInFront: { false }
        )
        await cards.handleStart(buildCard("one"))

        #expect(recorded.withLock { $0 } == [.backgroundTask(state: .started, remainingMs: 41_000), .backgroundTask(state: .ended, remainingMs: 41_000)])
    }

    @Test func whetherLiveActivitiesAreOffIsOnEveryWakeLine() async throws {
        let wakeId = buildId()
        let wake = buildWake()
        await wake.handleLiveActivities(LiveActivityFacts(startToken: nil, isAllowed: false))
        _ = await wake.handlePush(PushWake.toPayload(["aps": ["content-available": 1], "wake": wakeId, "wakeKind": "background"]))

        let receipt = try #require(try await waitForReceipts(wakeId).first)
        #expect(receipt.areLiveActivitiesOn == false)
    }

    @Test func theCardsDetailsHaveTheNamesTheRelaySends() throws {
        typealias Field = PushWakeOpenWireNames.ActivityStart
        #expect(String(describing: WakeAttributes.self) == Field.attributesType)
        let sent = Data(#"{"wakeId":"a1","sentAtMs":1000,"deadlineMs":21000}"#.utf8)
        let attributes = try JSONDecoder().decode(WakeAttributes.self, from: sent)
        #expect(attributes.deadlineMs == 21_000)
        let fields = try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(attributes)) as? [String: Any])
        #expect(Set(fields.keys) == [Field.wakeId, Field.sentAtMs, Field.deadlineMs])
    }

    @Test(arguments: [Int64(20_000), -1_000])
    func aRealCardStartedOutsideTheAppCodeIsNoticedOnceAndEnds(deadlineInMs: Int64) async throws {
        let wakeId = buildId()
        let atMs = SystemClock().nowMs()
        let card = try Activity.request(
            attributes: WakeAttributes(wakeId: wakeId, sentAtMs: atMs - 5_000, deadlineMs: atMs + deadlineInMs),
            content: .init(state: .connecting, staleDate: nil)
        )
        for _ in 0..<100 where card.activityState == .active { try await Task.sleep(for: .milliseconds(100)) }
        #expect(card.activityState != .active)
        #expect(try await waitForReceipts(wakeId).map(\.pushKind) == [.activity])
    }
}

@MainActor
private final class CardsHolder {
    var cards: WakeCards?
}
