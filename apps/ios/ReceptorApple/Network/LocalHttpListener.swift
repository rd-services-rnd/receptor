import Foundation
import Network
import ReceptorCore

final class LocalHttpListener: @unchecked Sendable {
    static let port: NWEndpoint.Port = 8765
    static let queueLabel = "app.receptor.ios.local-http"
    static let restartDelaySeconds = 5.0
    static let maxOpenConnections = 16

    private let responder: LocalHttpResponder
    private let queue = DispatchQueue(label: queueLabel)
    private var listener: NWListener?
    private var openConnections = 0

    static func startInDebugBuild(router: PhoneHttpRouter) -> LocalHttpListener? {
        #if DEBUG
        let listener = LocalHttpListener(router: router, addresses: LocalAddresses.list())
        listener.start()
        return listener
        #else
        return nil
        #endif
    }

    private init(router: PhoneHttpRouter, addresses: [String]) {
        responder = LocalHttpResponder(
            router: router,
            hostCheck: LocalHostCheck.build(port: Int(Self.port.rawValue), addresses: addresses)
        )
    }

    private func start() {
        queue.async { self.startOnQueue() }
    }

    private func startOnQueue() {
        guard listener == nil else {
            return
        }
        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        let created: NWListener
        do {
            created = try NWListener(using: parameters, on: Self.port)
        } catch {
            AppLog.record(.localListenerStartFailed)
            return
        }
        created.newConnectionHandler = { connection in
            self.accept(connection)
        }
        created.stateUpdateHandler = { state in
            if case .failed = state {
                AppLog.record(.localListenerFailed)
                self.restartLater()
            }
        }
        created.start(queue: queue)
        listener = created
    }

    private func accept(_ connection: NWConnection) {
        guard openConnections < Self.maxOpenConnections else {
            AppLog.record(.localConnectionRefusedFull)
            connection.cancel()
            return
        }
        openConnections += 1
        let onClose: @Sendable () -> Void = { self.queue.async { self.openConnections -= 1 } }
        LocalHttpConnection(connection: connection, responder: responder, queue: queue, onClose: onClose).start()
    }

    private func restartLater() {
        listener?.cancel()
        listener = nil
        queue.asyncAfter(deadline: .now() + Self.restartDelaySeconds) { self.startOnQueue() }
    }
}
