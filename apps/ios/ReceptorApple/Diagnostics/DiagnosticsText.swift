import Foundation
import ReceptorCore

enum DiagnosticsText {
    static let title = "Diagnostics"
    static let share = "Share report"
    static let making = "Making the report"
    static let shareFailed = "The report couldn’t be made. Try again."
    static let history = "Connection history"
    static let clear = "Clear history"
    static let cleared = "History cleared."
    static let clearFailed = "The history couldn’t be cleared. Try again."

    static let empty = "Nothing recorded yet."
    static let noInternet = "No internet"

    static func label(_ event: ConnectionEvent.Kind) -> String {
        switch event {
        case .processStarted(let stop):
            switch stop {
            case .firstStart, .updated, .stoppedByOwner, .stoppedBySystem, .lowMemory, .crash, .notResponding, .unknown:
                "App started"
            }
        case .socketOpened: "Phone connected"
        case .socketClosed(let reason, _, _):
            switch reason {
            case .replaced: "Phone reconnected"
            case .signedOut, .networkLost, .relayClosed, .failed, .paused, .backgrounded, .stopped: "Phone disconnected"
            }
        case .networkChanged(let network, let working):
            networkLabel(network, working: working)
        case .requestArrived(_, let route):
            switch route {
            case .mcp: "Agent request"
            case .file: "File link"
            case .controls: "Dashboard control"
            case .signIn, .token, .activity, .health: "Request arrived"
            }
        case .replyStarted: "Reply started"
        case .replyEnded(_, _, let outcome):
            switch outcome {
            case .ok: "Reply ended"
            case .failed: "Answer failed"
            case .timedOut: "No answer in time"
            case .unreachable: "Phone disconnected during a request"
            }
        case .requestCancelled: "Request cancelled"
        case .workChanged(_, let work):
            switch work {
            case .running: "Command running"
            case .waitingForApproval: "Waiting for approval"
            case .finished: "Command finished"
            }
        case .signInRenewal(let renewal):
            switch renewal {
            case .started: "Sign-in renewal started"
            case .finished: "Sign-in renewal finished"
            case .refused: "Sign-in renewal refused"
            case .interrupted: "Sign-in renewal interrupted"
            }
        case .backgroundTask(let state, _):
            switch state {
            case .started: "Background time started"
            case .refused: "Background time refused"
            case .ended: "Background time finished"
            }
        case .replyConfirmation(_, let confirmed, _):
            confirmed ? "Reply confirmed" : "Reply not confirmed"
        case .wakeChanged(let wake, _, _, _):
            switch wake {
            case .pushReceived: "Woken by push"
            case .connected: "Connected after push"
            case .notConnected: "Couldn’t connect after push"
            case .backgroundTimeEnded: "Background time ended"
            }
        }
    }

    private static func networkLabel(_ network: ConnectionEvent.Network, working: Bool) -> String {
        let name: String
        switch network {
        case .wifi: name = "Wi-Fi"
        case .mobile: name = "Mobile data"
        case .vpn: name = "VPN"
        case .other: name = "Other network"
        case .none: return "Phone offline"
        }
        return working ? name : "\(name) · \(noInternet)"
    }

    static func report(_ events: [ConnectionEvent]) throws -> String {
        let encoder = buildEncoder()
        let lines = try events.map { try line($0, encoder: encoder) }
        return "[\n\(lines.joined(separator: ",\n"))\n]\n"
    }

    static func line(_ event: ConnectionEvent) throws -> String {
        try line(event, encoder: buildEncoder())
    }

    private static func line(_ event: ConnectionEvent, encoder: JSONEncoder) throws -> String {
        String(decoding: try encoder.encode(VisibleEvent(item: event)), as: UTF8.self)
    }

    private static func buildEncoder() -> JSONEncoder {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return encoder
    }

    private struct VisibleEvent: Encodable {
        let item: ConnectionEvent

        func encode(to encoder: Encoder) throws {
            try item.encode(to: encoder, includeWakeDelay: DiagnosticsText.durationMs(item.event) != nil)
        }
    }

    static func durationMs(_ event: ConnectionEvent.Kind) -> Int64? {
        switch event {
        case .backgroundTask(_, let ms): ms
        case .wakeChanged(.pushReceived, 0, _, _): nil
        case .socketClosed(_, _, let ms), .replyStarted(_, let ms), .replyEnded(_, let ms, _),
             .replyConfirmation(_, _, let ms), .requestCancelled(_, let ms), .wakeChanged(_, let ms, _, _): ms
        case .processStarted, .socketOpened, .networkChanged, .requestArrived, .workChanged, .signInRenewal: nil
        }
    }
}
