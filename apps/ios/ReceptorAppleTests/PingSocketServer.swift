import Foundation
import Network
import Synchronization
import Testing

final class PingSocketServer: Sendable {
    private let listener: NWListener
    private let connections = Mutex<[NWConnection]>([])
    private let queue = DispatchQueue(label: "ping-socket-server")
    private let answersPings: Bool
    private let pings = AsyncStream.makeStream(of: Void.self)

    func waitForPing() async {
        var iterator = pings.stream.makeAsyncIterator()
        _ = await iterator.next()
    }

    init(answersPings: Bool) throws {
        let parameters = NWParameters.tcp
        parameters.requiredInterfaceType = .loopback
        parameters.defaultProtocolStack.applicationProtocols.insert(NWProtocolWebSocket.Options(), at: 0)
        self.answersPings = answersPings
        listener = try NWListener(using: parameters)
    }

    func start() async throws -> URL {
        listener.newConnectionHandler = { [weak self, queue, answersPings] connection in
            self?.connections.withLock { $0.append(connection) }
            connection.start(queue: queue)
            Self.receiveNext(connection, answersPings: answersPings, pings: self?.pings.continuation)
        }
        let states = AsyncStream<NWListener.State> { continuation in
            listener.stateUpdateHandler = { continuation.yield($0) }
        }
        listener.start(queue: queue)
        for await state in states where state == .ready {
            break
        }
        let port = try #require(listener.port)
        return try #require(URL(string: "ws://127.0.0.1:\(port.rawValue)/"))
    }

    func dropConnections() {
        let open = connections.withLock { open in
            defer { open = [] }
            return open
        }
        open.forEach { $0.forceCancel() }
    }

    func stop() {
        dropConnections()
        listener.cancel()
    }

    func send(_ text: String) {
        connections.withLock { $0 }.forEach { Self.send(text, on: $0) }
    }

    private static func receiveNext(
        _ connection: NWConnection, answersPings: Bool, pings: AsyncStream<Void>.Continuation?
    ) {
        connection.receiveMessage { content, _, _, error in
            guard error == nil else {
                connection.cancel()
                return
            }
            if content == Data("ping".utf8) {
                pings?.yield(())
                if answersPings { send("pong", on: connection) }
            }
            receiveNext(connection, answersPings: answersPings, pings: pings)
        }
    }

    private static func send(_ text: String, on connection: NWConnection) {
        let message = NWConnection.ContentContext(
            identifier: "text",
            metadata: [NWProtocolWebSocket.Metadata(opcode: .text)]
        )
        connection.send(content: Data(text.utf8), contentContext: message, completion: .idempotent)
    }
}
