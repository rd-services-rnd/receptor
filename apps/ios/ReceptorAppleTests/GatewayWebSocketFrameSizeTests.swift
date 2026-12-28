import Foundation
import Network
import ReceptorCore
import ReceptorProtocol
import Testing
@testable import Receptor

struct GatewayWebSocketFrameSizeTests {
    @Test(.timeLimit(.minutes(1)), arguments: [GatewayConstants.requestBodyMaxBytes, GatewayInput.maxFrameBytes])
    func theLargestFrameTheRelaySendsArrivesWhole(sizeBytes: Int) async throws {
        let frame = Data(repeating: 7, count: sizeBytes)
        let server = try OneFrameServer(frame: frame)
        defer { server.stop() }

        let session = try await URLSessionGatewayWebSocket().connect(url: await server.start(), headers: [], pingIntervalMs: 0)
        let event = try await session.receive()

        #expect(event == .frame(.binary(frame)))
        await session.close(code: 1000, reason: "")
    }
}

private final class OneFrameServer: Sendable {
    private let listener: NWListener
    private let frame: Data
    private let queue = DispatchQueue(label: "one-frame-server")

    init(frame: Data) throws {
        let parameters = NWParameters.tcp
        parameters.requiredInterfaceType = .loopback
        parameters.defaultProtocolStack.applicationProtocols.insert(NWProtocolWebSocket.Options(), at: 0)
        listener = try NWListener(using: parameters)
        self.frame = frame
    }

    func start() async throws -> String {
        listener.newConnectionHandler = { [frame, queue] connection in
            connection.stateUpdateHandler = { state in
                guard state == .ready else {
                    return
                }
                let message = NWConnection.ContentContext(
                    identifier: "frame",
                    metadata: [NWProtocolWebSocket.Metadata(opcode: .binary)]
                )
                connection.send(content: frame, contentContext: message, completion: .idempotent)
            }
            connection.start(queue: queue)
        }
        let states = AsyncStream<NWListener.State> { continuation in
            listener.stateUpdateHandler = { continuation.yield($0) }
        }
        listener.start(queue: queue)
        for await state in states where state == .ready {
            break
        }
        return "ws://127.0.0.1:\(try #require(listener.port).rawValue)/"
    }

    func stop() {
        listener.cancel()
    }
}
