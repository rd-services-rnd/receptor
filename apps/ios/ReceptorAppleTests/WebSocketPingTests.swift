import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct WebSocketPingTests {
    private static let droppedPings = 300
    private static let shortTimeout = Duration.milliseconds(300)
    private static let shortIntervalMs: Int64 = 50

    private func openTask(_ url: URL) async throws -> URLSessionWebSocketTask {
        let task = URLSession.shared.webSocketTask(with: url)
        try await WebSocketOpening.open(task)
        return task
    }

    @Test(.timeLimit(.minutes(1)))
    func aPingOnAConnectionThatDropsAndIsThenCancelledEndsOnce() async throws {
        let server = try PingSocketServer(answersPings: false)
        defer { server.stop() }
        let url = try await server.start()

        for round in 0..<Self.droppedPings {
            let task = try await openTask(url)
            let ping = WebSocketPing()
            let receiving = Task { try? await task.receive() }
            let pinging = Task { await ping.send(on: task) }
            await Task.yield()
            server.dropConnections()
            try await Task.sleep(for: .microseconds(round % 8 * 100))
            task.cancel(with: .goingAway, reason: nil)
            ping.finish(.ended)

            #expect(await pinging.value != .answered)
            _ = await receiving.value
        }
    }

    @Test(.timeLimit(.minutes(1)))
    func aConnectionThatAnswersItsPingsStaysOpenAndHidesTheAnswers() async throws {
        let server = try PingSocketServer(answersPings: true)
        defer { server.stop() }
        let session = try await openSession(server)

        let receiving = Task { try await session.receive() }
        try await Task.sleep(for: Self.shortTimeout * 3)
        server.send("still here")

        #expect(try await receiving.value == .frame(.text("still here")))
        #expect(!session.lostNetwork)
        await session.close(code: 1000, reason: "")
    }

    @Test(.timeLimit(.minutes(1)))
    func aConnectionThatNeverAnswersEndsAsALostNetwork() async throws {
        let server = try PingSocketServer(answersPings: false)
        defer { server.stop() }
        let session = try await openSession(server)

        await #expect(throws: GatewayWebSocketError.timeout) {
            try await session.receive()
        }
        #expect(session.lostNetwork)
    }

    @Test(.timeLimit(.minutes(1)))
    func closingAConnectionEndsAWaitingPingQuietly() async throws {
        let server = try PingSocketServer(answersPings: false)
        defer { server.stop() }
        let session = try await openSession(server, timeout: .seconds(30))

        try await Task.sleep(for: .milliseconds(Self.shortIntervalMs * 4))
        await session.close(code: 1000, reason: "")

        #expect(try await session.receive() == nil)
        #expect(!session.lostNetwork)
    }

    private func openSession(
        _ server: PingSocketServer,
        timeout: Duration = shortTimeout
    ) async throws -> URLSessionGatewayWebSocketSession {
        URLSessionGatewayWebSocketSession(
            task: try await openTask(try await server.start()),
            pingIntervalMs: Self.shortIntervalMs,
            pingTimeout: timeout
        )
    }
}
