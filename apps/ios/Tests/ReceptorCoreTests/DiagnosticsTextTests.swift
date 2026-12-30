import Foundation
import Testing
@testable import ConnectionDiagnostics
@testable import ReceptorCore

struct DiagnosticsTextTests {
    private func check(_ event: ConnectionEvent.Kind, _ label: String, _ duration: Int64? = nil) {
        #expect(DiagnosticsText.label(event) == label)
        #expect(DiagnosticsText.durationMs(event) == duration)
    }

    @Test func wakeTaskAndReplyChecksSurviveTheReport() throws {
        let checks: [(ConnectionEvent.Kind, String, Int64?)] = [
            (.backgroundTask(state: .started, remainingMs: 29_400), "Background time started", 29_400),
            (.backgroundTask(state: .refused), "Background time refused", nil),
            (.backgroundTask(state: .ended), "Background time finished", nil),
            (.replyConfirmation(requestId: nil, confirmed: true, afterMs: 42), "Reply confirmed", 42),
            (.replyConfirmation(requestId: nil, confirmed: false, afterMs: 2000), "Reply not confirmed", 2000)
        ]
        for (event, label, delay) in checks { check(event, label, delay) }
        let entries = checks.map { ConnectionEvent(atMs: 1, event: $0.0) }
        let report = try DiagnosticsText.report(entries)
        #expect(try JSONDecoder().decode([ConnectionEvent].self, from: Data(report.utf8)) == entries)
    }

    @Test func appAndPhone() {
        #expect(DiagnosticsText.empty == "Nothing recorded yet.")
        for stop in ConnectionEvent.LastStop.allCases {
            check(.processStarted(lastStop: stop), "App started")
        }
        check(.socketOpened(clockSkewMs: -50), "Phone connected")
        for reason in ConnectionEvent.Reason.allCases {
            check(.socketClosed(reason: reason, closeCode: nil, lastedMs: 72),
                  reason == .replaced ? "Phone reconnected" : "Phone disconnected", 72)
        }
    }

    @Test func networks() {
        let labels = ["Wi-Fi", "Mobile data", "VPN", "Other network", "Phone offline"]
        #expect(labels.count == ConnectionEvent.Network.allCases.count)
        for (network, label) in zip(ConnectionEvent.Network.allCases, labels) {
            check(.networkChanged(network: network, isWorking: true), label)
            check(.networkChanged(network: network, isWorking: false), network == .none ? label : label + " · No internet")
        }
    }

    @Test func requestsAndReplies() {
        let routes = ["Agent request", "Request arrived", "Request arrived", "Request arrived",
                      "Request arrived", "Dashboard control", "File link"]
        #expect(routes.count == ConnectionEvent.Route.allCases.count)
        for (route, label) in zip(ConnectionEvent.Route.allCases, routes) {
            check(.requestArrived(requestId: nil, route: route), label)
        }
        check(.replyStarted(requestId: nil, afterMs: 3), "Reply started", 3)
        let replies = ["Reply ended", "Answer failed", "No answer in time", "Phone disconnected during a request"]
        #expect(replies.count == ConnectionEvent.Outcome.allCases.count)
        for (outcome, label) in zip(ConnectionEvent.Outcome.allCases, replies) {
            check(.replyEnded(requestId: nil, durationMs: 19, outcome: outcome), label, 19)
        }
        check(.requestCancelled(requestId: nil, afterMs: 11), "Request cancelled", 11)
    }

    @Test func workRenewalAndWake() {
        check(.workChanged(requestId: nil, work: .running), "Command running")
        check(.workChanged(requestId: nil, work: .waitingForApproval), "Waiting for approval")
        check(.workChanged(requestId: nil, work: .finished), "Command finished")
        check(.signInRenewal(renewal: .started), "Sign-in renewal started")
        check(.signInRenewal(renewal: .finished), "Sign-in renewal finished")
        check(.signInRenewal(renewal: .refused), "Sign-in renewal refused")
        check(.signInRenewal(renewal: .interrupted), "Sign-in renewal interrupted")
        check(.wakeChanged(wake: .pushReceived, afterMs: 0), "Woken by push")
        check(.wakeChanged(wake: .connected, afterMs: 50, tries: 3), "Connected after push", 50)
        check(.wakeChanged(wake: .notConnected, afterMs: 70, tries: 9), "Couldn’t connect after push", 70)
        check(.wakeChanged(wake: .backgroundTimeEnded, afterMs: 600), "Background time ended", 600)
    }

    @Test func onlyThePushReceiptOmitsItsFixedZeroFromVisibleReports() throws {
        let receipt = ConnectionEvent(atMs: 10, event: .wakeChanged(wake: .pushReceived, afterMs: 0))
        let connected = ConnectionEvent(atMs: 10, event: .wakeChanged(wake: .connected, afterMs: 0))
        let ended = ConnectionEvent(atMs: 40, event: .wakeChanged(wake: .backgroundTimeEnded, afterMs: 30))
        let events = [receipt, connected, ended]
        let saved = try ConnectionHistory.report(events)
        #expect(try JSONDecoder().decode([ConnectionEvent].self, from: saved) == events)
        #expect(DiagnosticsText.durationMs(connected.event) == 0)
        let detail = try DiagnosticsText.line(receipt)
        #expect(detail == #"{"atMs":10,"event":"wake_changed","wake":"push_received"}"#)
        let report = try DiagnosticsText.report(events)
        let rows = try #require(JSONSerialization.jsonObject(with: Data(report.utf8)) as? [[String: Any]])
        #expect(rows[0]["afterMs"] == nil)
        #expect(rows[1]["afterMs"] as? Int == 0)
        #expect(rows[2]["afterMs"] as? Int == 30)
    }

    @Test func theReportHoldsEachEventOnItsOwnLine() throws {
        let events = (0..<3).map { ConnectionEvent(atMs: $0, event: .networkChanged(network: .wifi, isWorking: true)) }
        let report = try DiagnosticsText.report(events)
        let lines = report.split(separator: "\n").map(String.init)
        #expect(lines.first == "[")
        #expect(lines.last == "]")
        #expect(try lines.dropFirst().dropLast().map { $0.hasSuffix(",") ? String($0.dropLast()) : $0 } == events.map(DiagnosticsText.line))
        #expect(try JSONDecoder().decode([ConnectionEvent].self, from: Data(report.utf8)) == events)
    }

    @Test func aReportWithNoEventsIsStillJson() throws {
        #expect(try JSONDecoder().decode([ConnectionEvent].self, from: Data(DiagnosticsText.report([]).utf8)).isEmpty)
    }

    @Test func theShareButtonsWords() {
        #expect(DiagnosticsText.share == "Share report")
        #expect(DiagnosticsText.making == "Making the report")
        #expect(DiagnosticsText.shareFailed == "The report couldn’t be made. Try again.")
    }

    @Test func continuousElapsedTimeIncludesTheWholeSleepInterval() {
        let start: ContinuousClock.Instant = .now
        let resumed = start.advanced(by: .seconds(3600) + .milliseconds(15))
        #expect(start.elapsedMs(until: resumed) == 3_600_015)
        let push = PushWakeSignal(wakeId: "private", kind: .background)
        var history = WakeHistory()
        history.observe(.pushReceived(push, budgetMs: nil), phase: .sleeping, now: start, record: { _ in })
        history.observe(.webSocketConnected, phase: .connecting, now: resumed) { event in
            #expect(DiagnosticsText.durationMs(event) == 3_600_015)
        }
    }
}
