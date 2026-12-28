import Foundation
import Synchronization
import Testing
@testable import ReceptorCore

private final class HistorySink: Sendable {
    let events = Mutex<[ConnectionEvent.Kind]>([])
    func record(_ event: ConnectionEvent.Kind) { events.withLock { $0.append(event) } }
    var all: [ConnectionEvent.Kind] { events.withLock { $0 } }
}

private struct HistoryHandler: GatewayRequestHandler {
    func handle(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) async throws {
        RequestHistory.current?.work(.waitingForApproval)
        try await exchange.respond(.text(status: 200, contentType: "text/plain", body: "private result"))
    }
}

struct ConnectionHistoryTests {
    private struct Contract: Decodable {
        let retentionDays: Int64
        let maxEvents: Int
        let common: [String]
        let events: [String: [String]]
        let nullable: [String]
        let platformOnly: [String: [String]]
        let values: [String: [String]]
    }

    @Test func matchesSharedContract() throws {
        let path = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Vectors/connection-history.json")
        let contract = try JSONDecoder().decode(Contract.self, from: Data(contentsOf: path))
        #expect(contract.retentionDays == ConnectionHistory.retentionDays)
        #expect(contract.maxEvents == ConnectionHistory.limit)
        #expect(contract.platformOnly["ios"] == ["wake_changed"])
        let samples: [ConnectionEvent.Kind] = [
            .processStarted(lastStop: .unknown), .socketOpened(clockSkewMs: nil),
            .socketClosed(reason: .paused, closeCode: nil, lastedMs: 50),
            .networkChanged(network: .mobile, isWorking: true),
            .requestArrived(requestId: nil, route: .activity), .replyStarted(requestId: nil, afterMs: 1),
            .replyEnded(requestId: nil, durationMs: 2, outcome: .ok), .requestCancelled(requestId: nil, afterMs: 3),
            .workChanged(requestId: nil, work: .running), .signInRenewal(renewal: .finished),
            .wakeChanged(wake: .pushReceived, afterMs: 0)
        ]
        let entries = samples.map { ConnectionEvent(atMs: 123, event: $0) }
        let data = try ConnectionHistory.report(entries)
        #expect(try JSONDecoder().decode([ConnectionEvent].self, from: data) == entries)
        let rows = try #require(JSONSerialization.jsonObject(with: data) as? [[String: Any]])
        let names = Set(rows.compactMap { $0["event"] as? String })
        #expect(names == Set(contract.events.keys).subtracting(contract.platformOnly["android"] ?? []))
        var nulls = Set<String>()
        for row in rows {
            let name = try #require(row["event"] as? String)
            let keys = try #require(contract.events[name])
            #expect(Set(row.keys) == Set(contract.common + keys))
            #expect(row["atMs"] as? Int == 123)
            for (key, value) in row where value is NSNull { nulls.insert(key) }
        }
        #expect(nulls == Set(contract.nullable))
        let values = [
            "lastStop": ConnectionEvent.LastStop.allCases.map(\.rawValue),
            "reason": ConnectionEvent.Reason.allCases.map(\.rawValue),
            "network": ConnectionEvent.Network.allCases.map(\.rawValue),
            "route": ConnectionEvent.Route.allCases.map(\.rawValue),
            "outcome": ConnectionEvent.Outcome.allCases.map(\.rawValue),
            "work": ConnectionEvent.Work.allCases.map(\.rawValue),
            "renewal": ConnectionEvent.Renewal.allCases.map(\.rawValue),
            "wake": ConnectionEvent.Wake.allCases.map(\.rawValue)
        ]
        #expect(values == contract.values.filter { $0.key != "module" })
    }

    @Test func keepsOnlyNewestUnexpiredEvents() {
        var history = ConnectionHistory()
        history.update((0...2000).map { ConnectionEvent(atMs: Int64($0), event: .socketOpened(clockSkewMs: nil)) }, nowMs: 2000)
        #expect(history.entries.count == 2000)
        #expect(history.entries.first?.atMs == 1)
        history.update([], nowMs: ConnectionHistory.lifetimeMs + 1999)
        #expect(history.entries.map(\.atMs) == [2000])
        history.update([], nowMs: ConnectionHistory.lifetimeMs + 2000)
        #expect(history.entries.isEmpty)
    }

    @Test func scheduledExpiryRewritesStorageWithoutAnotherEvent() async throws {
        let clock = SystemClock()
        let old = ConnectionEvent(atMs: clock.nowMs() - ConnectionHistory.lifetimeMs + 350, event: .socketOpened(clockSkewMs: 1))
        let saved = Mutex<[[ConnectionEvent]]>([])
        let journal = ConnectionJournal(clock: clock, load: { [old] }, append: { _ in true }, save: { rows in
            saved.withLock { $0.append(rows) }
            return true
        })
        #expect(await journal.snapshot() == [old])
        for _ in 0..<100 {
            if saved.withLock({ $0.last == [] }) { break }
            try await Task.sleep(for: .milliseconds(20))
        }
        #expect(saved.withLock { $0.last == [] })
        #expect(await journal.snapshot().isEmpty)
    }

    @Test func clearingRemovesSavedAndQueuedEventsButKeepsLaterOnes() async throws {
        let event = ConnectionEvent(atMs: SystemClock().nowMs(), event: .processStarted(lastStop: .unknown))
        let saved = Mutex([event])
        let journal = ConnectionJournal(clock: SystemClock(), load: { saved.withLock { $0 } }, append: { row in
            saved.withLock { $0.append(row) }
            return true
        }, save: { rows in
            saved.withLock { $0 = rows }
            return true
        })
        let before = ContinuousClock.now
        await journal.append(event)
        #expect(await journal.clear(askOwner: { true }) == .cleared)
        await journal.append(event, queuedAt: before)
        #expect(await journal.snapshot().isEmpty)
        #expect(saved.withLock { $0.isEmpty })
        await journal.append(event)
        #expect(await journal.snapshot() == [event])
        #expect(saved.withLock { $0 == [event] })
    }

    @Test func failedClearPreservesHistory() async {
        let event = ConnectionEvent(atMs: SystemClock().nowMs(), event: .processStarted(lastStop: .unknown))
        let journal = ConnectionJournal(clock: SystemClock(), load: { [event] }, append: { _ in false }, save: { _ in false })
        #expect(await journal.snapshot() == [event])
        #expect(await journal.clear(askOwner: { true }) == .writeFailed)
        #expect(await journal.snapshot() == [event])
    }

    @Test func failedWriteKeepsEntriesAvailable() async {
        let journal = ConnectionJournal(clock: SystemClock(), load: { [] }, append: { _ in false }, save: { _ in false })
        let row = ConnectionEvent(atMs: SystemClock().nowMs(), event: .processStarted(lastStop: .unknown))
        await journal.append(row)
        #expect(await journal.snapshot() == [row])
    }

    private let id = String(repeating: "a", count: 32)

    private func request(_ path: String) -> GatewayInput.Request {
        GatewayInput.Request(id: id, method: "GET", path: path, query: ["private": "private"],
                             headers: ["Authorization": "private"], body: .text("private"))
    }

    @Test func gatewayRecordsOnlyTypedFacts() async throws {
        let sink = HistorySink()
        let link = GatewayLink(handler: HistoryHandler(), recordConnection: sink.record,
                               reportUsageLimit: { _ in }, recordFailure: { _ in })
        let phone = EnrolledPhone.parse(id: "0123456789ab", recordFailure: { _ in })
        await link.start(request("/health"), phone: phone, send: { _ in })
        for _ in 0..<100 where await link.activeRequestCount != 0 {
            try await Task.sleep(for: .milliseconds(5))
        }
        let events = sink.all
        let key = try #require(ConnectionEvent.RequestId(id))
        try #require(events.count == 6)
        #expect(events[0] == .requestArrived(requestId: key, route: .health))
        #expect(events[1] == .workChanged(requestId: key, work: .running))
        #expect(events[2] == .workChanged(requestId: key, work: .waitingForApproval))
        guard case .replyStarted(key, _) = events[3], case .replyEnded(key, _, .ok) = events[4] else {
            Issue.record("Missing reply")
            return
        }
        #expect(events[5] == .workChanged(requestId: key, work: .finished))
        let report = try ConnectionHistory.report(events.map { ConnectionEvent(atMs: 0, event: $0) })
        let text = String(decoding: report, as: UTF8.self)
        #expect(!text.contains("private"))
        #expect(!text.contains("0123456789ab"))
        #expect(text.contains(id))
        #expect(RequestHistory(request("/private"), record: sink.record) == nil)
        #expect(ConnectionEvent.RequestId(id.uppercased()) == nil)
        #expect(throws: DecodingError.self) {
            try JSONDecoder().decode(ConnectionEvent.RequestId.self, from: Data(#""private""#.utf8))
        }
    }

    @Test func cancellationInterruptsRenewalOnce() throws {
        let sink = HistorySink()
        let history = try #require(RequestHistory(request("/health"), record: sink.record))
        history.beginRenewal()
        history.finish(cancelled: true)
        history.finish()
        #expect(sink.all.count == 5)
        #expect(sink.all.contains(.signInRenewal(renewal: .interrupted)))
        #expect(sink.all.contains { if case .requestCancelled = $0 { return true }; return false })
    }

    @Test func pushIsTheTimeOrigin() {
        let sink = HistorySink()
        let start = ContinuousClock.now
        let push = PushWakeSignal(wakeId: "private", kind: .background)
        var history = WakeHistory()
        history.observe(.pushReceived(push, budgetMs: 100), phase: .sleeping, now: start, record: sink.record)
        history.observe(.webSocketConnected, phase: .connecting, now: start + .milliseconds(20), record: sink.record)
        history.observe(.backgroundBudgetExpiring, phase: .serving, now: start + .milliseconds(90), record: sink.record)
        #expect(sink.all == [
            .wakeChanged(wake: .pushReceived, afterMs: 0), .wakeChanged(wake: .connected, afterMs: 20),
            .wakeChanged(wake: .backgroundTimeEnded, afterMs: 90)
        ])
    }

    @Test func pushTimingIncludesAddressLookup() {
        let sink = HistorySink()
        let start = ContinuousClock.now
        let push = PushWakeSignal(wakeId: "private", kind: .background)
        var history = WakeHistory()
        history.observe(.pushReceived(push, budgetMs: 100), phase: .sleeping, receivedAt: start,
                        now: start + .milliseconds(10), record: sink.record)
        history.observe(.webSocketConnected, phase: .connecting, now: start + .milliseconds(30), record: sink.record)
        #expect(sink.all == [.wakeChanged(wake: .connected, afterMs: 30)])
    }

    private func makeLink() -> (HistorySink, FakeWebSocketSession, HostedLink, GatewayLink) {
        let sink = HistorySink()
        let session = FakeWebSocketSession()
        let gateway = GatewayLink(handler: HistoryHandler(), recordConnection: sink.record,
                                  reportUsageLimit: { _ in }, recordFailure: { _ in })
        let enrolment = HostedEnrolment(control: "relay.example.test", id: "0123456789ab",
                                       secret: String(repeating: "a", count: 64), host: "phone.example.test")
        let link = HostedLink(
            control: enrolment.control, pass: .none, store: InMemoryEnrolmentStore(enrolment: enrolment),
            gateway: gateway, http: FakeHttpPort(), webSocket: FakeWebSocketPort { _, _ in session },
            recordFailure: { _ in }, reconnect: .onDemand
        )
        return (sink, session, link, gateway)
    }

    enum BackgroundClose: CaseIterable { case immediate, idle, budget }

    @Test(arguments: BackgroundClose.allCases)
    func backgroundClosesAreDistinctFromOtherStops(scenario: BackgroundClose) async throws {
        let (sink, _, link, gateway) = makeLink()
        let driver = PushWakeDriver(
            machine: PushWakeMachine(phase: .serving, isForeground: true),
            link: HostedLinkWakePort(link: link, gateway: gateway, notifyOwner: { _ in }),
            clock: SystemClock(), sleeper: SystemGatewaySleeper(), recordFailure: { _ in }
        )
        await link.start()
        await link.waitForState { if case .asleep = $0 { return true }; return false }
        await driver.handle(.backgroundEntered(budgetMs: scenario == .immediate ? 0 : 25_000))
        if scenario != .immediate {
            #expect(sink.all.count == 1)
            await driver.handle(scenario == .idle ? .timerFired(.idleTimeout) : .backgroundBudgetExpiring)
        }
        let events = sink.all
        try #require(events.count == 2)
        guard case .socketClosed(let reason, _, _) = events[1] else {
            Issue.record("Missing socket close")
            return
        }
        #expect(reason == .backgrounded)
    }

    @Test func backgroundExpiryUsesLatestPushEvenAfterIdleOrBackgroundEntryWithoutPush() {
        let sink = HistorySink()
        let start = ContinuousClock.now
        var history = WakeHistory()
        history.observe(.backgroundEntered(budgetMs: 100), phase: .serving, now: start, record: sink.record)
        history.observe(.backgroundBudgetExpiring, phase: .serving, now: start + .milliseconds(50), record: sink.record)
        #expect(sink.all.last == .wakeChanged(wake: .backgroundTimeEnded, afterMs: 50))
        history.observe(.backgroundEntered(budgetMs: 100), phase: .serving, now: start, record: sink.record)
        let signal = PushWakeSignal(wakeId: "private", kind: .background)
        for delay in [10, 30] {
            history.observe(.pushReceived(signal, budgetMs: 100), phase: .serving,
                            now: start + .milliseconds(delay), record: sink.record)
        }
        history.observe(.timerFired(.idleTimeout), phase: .serving, now: start + .milliseconds(40), record: sink.record)
        history.observe(.backgroundBudgetExpiring, phase: .sleeping, now: start + .milliseconds(90), record: sink.record)
        #expect(sink.all.last == .wakeChanged(wake: .backgroundTimeEnded, afterMs: 60))
    }

    @Test func hostedLoopRecordsOneCloseWithoutRelayText() async throws {
        let (sink, session, link, _) = makeLink()
        await session.push(.closed(code: 4000, reason: "private"))
        await link.start()
        await link.waitForState { if case .failed = $0 { return true }; return false }
        await link.stop()
        let events = sink.all
        try #require(events.count == 2)
        #expect(events[0] == .socketOpened(clockSkewMs: nil))
        guard case .socketClosed(.replaced, 4000, _) = events[1] else {
            Issue.record("Wrong close reason")
            return
        }
    }

    @Test func signalSelectionUsesOnlyKnownFacts() {
        #expect(ConnectionEvent.clockSkewMs(dateHeader: nil, nowMs: 0) == nil)
        #expect(ConnectionEvent.clockSkewMs(dateHeader: "invalid", nowMs: 0) == nil)
        #expect(ConnectionEvent.clockSkewMs(dateHeader: "Thu, 01 Jan 1970 00:00:01 GMT", nowMs: 250) == 750)
        #expect(ConnectionEvent.clockSkewMs(dateHeader: "Thu, 01 Jan 1970 00:00:01 GMT", nowMs: 1250) == -250)
        #expect(HostedLink.remoteReason(code: 4000) == .replaced)
        #expect(HostedLink.remoteReason(code: nil) == .relayClosed)
        #expect(HostedLink.remoteReason(code: HostedLink.relayDeletedCloseCode) == .signedOut)
        #expect(ConnectionEvent.path(isWorking: true, wifi: false, mobile: false, other: true)
                == .networkChanged(network: .other, isWorking: true))
    }
}
