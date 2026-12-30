import Foundation
import Testing
@testable import ConnectionDiagnostics
@testable import ReceptorCore

struct PushReceiptTests {
    private struct Contract: Decodable {
        struct Receipt: Decodable {
            let fields: [String]
            let values: [String: [String]]
        }
        let pushReceipt: Receipt
    }

    private static let receipt = PushReceipt(
        pushKind: .background, pushDelayMs: 1_240, isCharging: false, batteryPercent: 60, isLowPowerOn: true, backgroundRefresh: .on,
        wakeId: ConnectionEvent.RequestId(String(repeating: "a1", count: 16)), sentAtMs: 5, isProtectedDataAvailable: false,
        wasAppRunning: true, areLiveActivitiesOn: false
    )

    private func received(_ push: PushReceipt?) -> ConnectionEvent {
        ConnectionEvent(atMs: 10, event: .wakeChanged(wake: .pushReceived, afterMs: 0, push: push))
    }

    private func decode(_ line: String) throws -> ConnectionEvent {
        try JSONDecoder().decode(ConnectionEvent.self, from: Data(line.utf8))
    }

    @Test func aReceivedPushIsStoredAndCopiedWithItsFacts() throws {
        let event = received(Self.receipt)
        let saved = try ConnectionHistory.report([event])
        #expect(try JSONDecoder().decode([ConnectionEvent].self, from: saved) == [event])
        #expect(try DiagnosticsText.line(event) == #"{"areLiveActivitiesOn":false,"atMs":10,"backgroundRefresh":"on","batteryPercent":60,"event":"wake_changed","isCharging":false,"isLowPowerOn":true,"isProtectedDataAvailable":false,"pushDelayMs":1240,"pushKind":"background","sentAtMs":5,"wake":"push_received","wakeId":"a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1a1","wasAppRunning":true}"#)
        #expect(DiagnosticsText.label(event.event) == "Woken by push")
        #expect(DiagnosticsText.durationMs(event.event) == nil)
    }

    @Test func theFieldsAndValuesMatchTheSharedContract() throws {
        let path = URL(fileURLWithPath: #filePath).appendingPathComponent("../../../../../protocol/connection-history.json").standardizedFileURL
        let contract = try JSONDecoder().decode(Contract.self, from: Data(contentsOf: path)).pushReceipt
        let row = try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(Self.receipt)) as? [String: Any])
        #expect(Set(row.keys) == Set(contract.fields))
        #expect(contract.values == [
            "pushKind": PushWakeOpenWireNames.ProvisionalWakeKind.allCases.map(\.rawValue),
            "backgroundRefresh": BackgroundRefresh.allCases.map(\.rawValue),
        ])
    }

    @Test func historyFromBeforeTheseFactsStillOpens() throws {
        #expect(try decode(#"{"event":"wake_changed","atMs":10,"wake":"push_received","afterMs":0}"#) == received(nil))
    }

    @Test func aReceivedPushFromBuild14StillOpens() throws {
        let line = #"{"event":"wake_changed","atMs":10,"wake":"push_received","afterMs":0,"pushKind":"background","pushDelayMs":1240,"isCharging":false,"batteryPercent":60,"isLowPowerOn":true,"backgroundRefresh":"on"}"#
        let push = PushReceipt(
            pushKind: .background, pushDelayMs: 1_240, isCharging: false, batteryPercent: 60, isLowPowerOn: true, backgroundRefresh: .on
        )
        #expect(try decode(line) == received(push))
    }

    @Test func theAppCountsAsRunningOnlyOnceItsLaunchIsWellPast() {
        #expect(!PushReceipt.wasAppRunning(launchedAgoMs: 0))
        #expect(!PushReceipt.wasAppRunning(launchedAgoMs: 10_000))
        #expect(PushReceipt.wasAppRunning(launchedAgoMs: 10_001))
    }

    @Test func theNumberOfTriesIsStoredAndHistoryWithoutItStillOpens() throws {
        let line = #"{"afterMs":5200,"atMs":10,"event":"wake_changed","tries":4,"wake":"connected"}"#
        let event = ConnectionEvent(atMs: 10, event: .wakeChanged(wake: .connected, afterMs: 5_200, tries: 4))
        #expect(try decode(line) == event)
        #expect(try DiagnosticsText.line(event) == line)
        let build14 = #"{"event":"wake_changed","atMs":10,"wake":"connected","afterMs":5200}"#
        #expect(try decode(build14) == ConnectionEvent(atMs: 10, event: .wakeChanged(wake: .connected, afterMs: 5_200)))
    }

    @Test func aFactThatCouldNotBeReadIsLeftOut() throws {
        let line = #"{"event":"wake_changed","atMs":10,"wake":"push_received","afterMs":0,"pushKind":"alert","isLowPowerOn":false,"backgroundRefresh":"off"}"#
        let push = PushReceipt(pushKind: .alert, pushDelayMs: nil, isCharging: nil, batteryPercent: nil, isLowPowerOn: false, backgroundRefresh: .off)
        #expect(try decode(line) == received(push))
        #expect(!(try DiagnosticsText.report([received(push)])).contains("null"))
    }

    @Test func onlyAReceivedPushKeepsTheFacts() throws {
        let line = #"{"event":"wake_changed","atMs":10,"wake":"connected","afterMs":5,"batteryPercent":60}"#
        #expect(try decode(line) == ConnectionEvent(atMs: 10, event: .wakeChanged(wake: .connected, afterMs: 5)))
    }

    @Test func theDelayKeepsItsSignAndIsAbsentWithoutASendTime() {
        #expect(PushReceipt.delayMs(sentAtMs: 1_000, receivedAtMs: 31_500) == 30_500)
        #expect(PushReceipt.delayMs(sentAtMs: 1_000, receivedAtMs: 400) == -600)
        #expect(PushReceipt.delayMs(sentAtMs: nil, receivedAtMs: 400) == nil)
    }

    @Test(arguments: [(0.0, 0), (0.04, 0), (0.05, 10), (0.44, 40), (0.46, 50), (1.0, 100), (-1.0, nil)] as [(Float, Int?)])
    func theBatteryLevelIsRoundedToTenPercent(level: Float, percent: Int?) {
        #expect(PushReceipt.roundBatteryPercent(level) == percent)
    }
}
