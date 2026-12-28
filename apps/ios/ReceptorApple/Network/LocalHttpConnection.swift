import Foundation
import Network
import ReceptorCore

final class LocalHttpConnection: @unchecked Sendable {
    static let receiveMaxBytes = 64 * 1024
    static let idleTimeoutSeconds = 30.0
    static let unknownHostStatus = 421
    static let unknownHostText = "This address isn't known to Receptor.\n"
    static let originRefusedStatus = 403
    static let originRefusedMessage = "Origin not allowed"
    static let hostHeader = "host"
    static let originHeader = "origin"
    private static let zoneMarker: Character = "%"

    private let connection: NWConnection
    private let responder: LocalHttpResponder
    private let queue: DispatchQueue
    private let onClose: @Sendable () -> Void
    private var buffer = Data()
    private var idleDeadline: DispatchWorkItem?

    init(connection: NWConnection, responder: LocalHttpResponder, queue: DispatchQueue, onClose: @escaping @Sendable () -> Void) {
        self.connection = connection
        self.responder = responder
        self.queue = queue
        self.onClose = onClose
    }

    func start() {
        connection.stateUpdateHandler = { [connection, onClose] state in
            switch state {
            case .failed:
                AppLog.record(.localConnectionFailed)
                connection.cancel()
            case .cancelled:
                onClose()
            default:
                return
            }
        }
        connection.start(queue: queue)
        receive()
    }

    private func receive() {
        scheduleIdleDeadline()
        connection.receive(minimumIncompleteLength: 1, maximumLength: Self.receiveMaxBytes) { data, _, isComplete, error in
            self.idleDeadline?.cancel()
            if let data {
                self.buffer.append(data)
            }
            if error != nil {
                AppLog.record(.localConnectionFailed)
                self.connection.cancel()
                return
            }
            if isComplete && (data?.isEmpty ?? true) {
                self.connection.cancel()
                return
            }
            self.process()
        }
    }

    private func process() {
        switch LocalHttpParser.parse(buffer) {
        case .needMore:
            receive()
        case .reject(let status, let text):
            AppLog.record(.localRequestUnreadable)
            send(.text(status: status, body: text), keepAlive: false)
        case .message(let message, let consumedBytes):
            buffer.removeFirst(consumedBytes)
            let peer = findPeerAddress()
            Task {
                let response = await self.responder.respond(message, peerAddress: peer)
                self.send(response, keepAlive: !message.wantsClose)
            }
        }
    }

    private func scheduleIdleDeadline() {
        idleDeadline?.cancel()
        let deadline = DispatchWorkItem { [connection] in
            AppLog.record(.localConnectionIdleClosed)
            connection.cancel()
        }
        idleDeadline = deadline
        queue.asyncAfter(deadline: .now() + Self.idleTimeoutSeconds, execute: deadline)
    }

    private func send(_ response: PhoneHttpResponse, keepAlive: Bool) {
        let data = LocalHttpResponseWriter.build(response, keepAlive: keepAlive)
        connection.send(content: data, completion: .contentProcessed { error in
            if error != nil {
                AppLog.record(.localResponseUnsent)
                self.connection.cancel()
                return
            }
            if keepAlive {
                self.queue.async { self.process() }
            } else {
                self.connection.cancel()
            }
        })
    }

    private func findPeerAddress() -> String {
        guard case .hostPort(let host, _) = connection.endpoint else {
            return ""
        }
        let text = "\(host)"
        return text.split(separator: Self.zoneMarker, maxSplits: 1).first.map(String.init) ?? text
    }
}
