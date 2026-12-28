import Foundation
import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct PushWakeTests {
    private final class AddressLookups {
        var count = 0
        var lastIsForeground: Bool?
    }

    private func buildWake(_ lookups: AddressLookups) -> PushWake {
        PushWake(
            findAddress: { isForeground, _ in
                lookups.count += 1
                lookups.lastIsForeground = isForeground
                await Task.yield()
                return nil
            },
            enrolAddress: { _, _, _ in nil }
        )
    }

    private let wakeUserInfo: [AnyHashable: Any] = [
        "aps": ["content-available": 1],
        "wake": "w1",
        "wakeKind": "background",
    ]

    @Test func aPushFromTheRelayBecomesAPayloadTheParserReads() {
        let signal = PushWakePayloadParser.find(from: PushWake.toPayload(wakeUserInfo))

        #expect(signal == PushWakeSignal(wakeId: "w1", kind: .background))
    }

    @Test func aWakeWithNoReceptorAddressFinishesWithNoData() async {
        let lookups = AddressLookups()

        let result = await buildWake(lookups).handlePush(PushWake.toPayload(wakeUserInfo))

        #expect(result == .noData)
        #expect(lookups.count == 1)
        #expect(lookups.lastIsForeground == false)
    }

    @Test(.timeLimit(.minutes(1)))
    func thePushDeadlineIncludesAnUnfinishedAddressLookup() async {
        let lookup = AsyncStream.makeStream(of: Void.self)
        let wake = PushWake(
            findAddress: { _, _ in
                for await _ in lookup.stream {}
                return nil
            },
            enrolAddress: { _, _, _ in nil }
        )
        defer { lookup.continuation.finish() }
        let hold = BackgroundGrace(budgetMs: 20, start: { _ in .invalid })
        let result = await wake.handlePush(PushWake.toPayload(wakeUserInfo), hold: hold)
        #expect(result == .failed)
        #expect(hold.expired)
    }

    @Test func anUnreadablePushNeverLooksForTheAddress() async {
        let lookups = AddressLookups()

        let result = await buildWake(lookups).handlePush(PushWake.toPayload(["aps": ["alert": "hello"]]))

        #expect(result == .noData)
        #expect(lookups.count == 0)
    }

    @Test func aMissingAddressIsLookedForAgainOnTheNextWake() async {
        let lookups = AddressLookups()
        let wake = buildWake(lookups)

        _ = await wake.handlePush(PushWake.toPayload(wakeUserInfo))
        _ = await wake.handlePush(PushWake.toPayload(wakeUserInfo))

        #expect(lookups.count == 2)
    }

    @Test func twoLookupsAtOnceShareOneSearchForTheAddress() async {
        let lookups = AddressLookups()
        let wake = buildWake(lookups)

        async let first = wake.findCurrentAddress()
        async let second = wake.findCurrentAddress()
        _ = await (first, second)

        #expect(lookups.count == 1)
    }

    @Test(arguments: [
        (PushWakeOutcome?.some(.served), UIBackgroundFetchResult.newData),
        (.some(.idle), .noData),
        (.some(.noData), .noData),
        (.some(.paused), .noData),
        (.some(.failed), .failed),
        (.some(.retired), .failed),
        (nil, .failed),
    ])
    func aWakeOutcomeTellsIosWhetherItFetchedAnything(outcome: PushWakeOutcome?, result: UIBackgroundFetchResult) {
        #expect(PushWake.toFetchResult(outcome) == result)
    }
}
