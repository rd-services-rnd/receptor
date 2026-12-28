import Foundation
import Synchronization

public final class RequestHistory: Sendable {
    @TaskLocal public static var current: RequestHistory?

    private struct Progress {
        var ended = false
        var renewing = false
        var status: Int?
    }

    private let progress = Mutex(Progress())
    private let id: ConnectionEvent.RequestId
    private let record: ConnectionRecorder
    private let start = ContinuousClock.now

    init?(_ request: GatewayInput.Request, record: ConnectionRecorder?) {
        guard let record, let id = ConnectionEvent.RequestId(request.id), let route = Self.route(request) else { return nil }
        self.id = id
        self.record = record
        record(.requestArrived(requestId: id, route: route))
    }

    private static func route(_ request: GatewayInput.Request) -> ConnectionEvent.Route? {
        switch GatewayPath.find(method: request.method, path: request.path) {
        case .mcp: .mcp
        case .authorize, .authorizeWait: .signIn
        case .token: .token
        case .activity: .activity
        case .health: .health
        case .narrow: .controls
        case nil: FileLinkPath.find(method: request.method, path: request.path) == nil ? nil : .file
        }
    }

    public func work(_ state: ConnectionEvent.Work) {
        progress.withLock {
            if !$0.ended { record(.workChanged(requestId: id, work: state)) }
        }
    }

    func recordConfirmation(_ confirmed: Bool, afterMs: Int64) {
        record(.replyConfirmation(requestId: id, confirmed: confirmed, afterMs: afterMs))
    }

    func beginRenewal() {
        progress.withLock {
            guard !$0.ended else { return }
            $0.renewing = true
            record(.signInRenewal(renewal: .started))
        }
    }

    func started(status: Int) {
        progress.withLock {
            guard !$0.ended, $0.status == nil else { return }
            $0.status = status
            record(.replyStarted(requestId: id, afterMs: start.elapsedMs))
        }
    }

    func finish(cancelled: Bool = false, failed: Bool = false) {
        progress.withLock {
            guard !$0.ended else { return }
            $0.ended = true
            let status = $0.status ?? 500
            if $0.renewing {
                let interrupted = cancelled || failed || status >= 500
                record(.signInRenewal(renewal: interrupted ? .interrupted : status >= 400 ? .refused : .finished))
            }
            if cancelled {
                record(.requestCancelled(requestId: id, afterMs: start.elapsedMs))
            } else {
                let outcome: ConnectionEvent.Outcome = switch status {
                case 408, 504: .timedOut
                case 502, 503: .unreachable
                case 200..<400 where !failed: .ok
                default: .failed
                }
                record(.replyEnded(requestId: id, durationMs: start.elapsedMs, outcome: outcome))
            }
            record(.workChanged(requestId: id, work: .finished))
        }
    }
}

extension ContinuousClock.Instant {
    public var elapsedMs: Int64 {
        elapsedMs(until: .now)
    }

    func elapsedMs(until end: Self) -> Int64 {
        let parts = duration(to: end).components
        return parts.seconds * 1_000 + parts.attoseconds / 1_000_000_000_000_000
    }
}
