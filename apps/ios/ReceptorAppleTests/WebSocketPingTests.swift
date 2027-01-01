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
            await server.waitForPing()
            server.dropConnections()
            try await Task.sleep(for: .microseconds(round % 8 * 100))
            task.cancel(with: .goingAway, reason: nil)
            await ping.close()

            let outcome = await pinging.value
            #expect(outcome != .answered)
            #expect(outcome != .unanswered)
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

    @Test(.timeLimit(.minutes(1)))
    func onlyTheCorrespondingPongConfirmsAndTimeoutLeavesTheSocketUsable() async throws {
        let server = try PingSocketServer(answersPings: false)
        defer { server.stop() }
        let session = URLSessionGatewayWebSocketSession(
            task: try await openTask(try await server.start()), pingIntervalMs: 0
        )
        let first = Task { await session.confirmFrames() }
        await server.waitForPing()
        server.send("request")
        #expect(try await session.receive() == .frame(.text("request")))
        #expect(await first.value == false)
        #expect(!session.lostNetwork)

        let second = Task { await session.confirmFrames() }
        await server.waitForPing()
        server.send("pong")
        server.send("next")
        #expect(try await session.receive() == .frame(.text("next")))
        #expect(await second.value == false)

        let third = Task { await session.confirmFrames() }
        await server.waitForPing()
        server.send("pong")
        server.send("pong")
        server.send("last")
        #expect(try await session.receive() == .frame(.text("last")))
        #expect(await third.value)
        await session.close(code: 1000, reason: "")
    }

    @Test(.timeLimit(.minutes(1)))
    func aHeartbeatAnsweredByTrafficCannotConfirmTheNextReply() async throws {
        let server = try PingSocketServer(answersPings: false)
        defer { server.stop() }
        let task = try await openTask(try await server.start())
        let ping = WebSocketPing()
        let heartbeat = Task { await ping.send(on: task) }
        await server.waitForPing()
        await ping.receivedFrame(isPong: false)
        #expect(await heartbeat.value == .answered)
        let check = Task { await ping.send(on: task, timeout: Self.shortTimeout, requiresPong: true) }
        await server.waitForPing()
        await ping.receivedFrame(isPong: true)
        #expect(await check.value == .unanswered)
        task.cancel(with: .normalClosure, reason: nil)
    }

    @Test(.timeLimit(.minutes(1)))
    func replacingASocketEndsAllItsConfirmationsAndCannotConsumeTheNewPong() async throws {
        let server = try PingSocketServer(answersPings: false)
        defer { server.stop() }
        let url = try await server.start()
        let old = URLSessionGatewayWebSocketSession(task: try await openTask(url), pingIntervalMs: 0)
        let reply = Task { await old.confirmFrames() }
        let idle = Task { await old.confirmFrames() }
        await server.waitForPing()
        await server.waitForPing()
        await old.close(code: 1000, reason: "")
        #expect(await reply.value == false)
        #expect(await idle.value == false)
        #expect(await old.confirmFrames() == false)

        let replacement = URLSessionGatewayWebSocketSession(task: try await openTask(url), pingIntervalMs: 0)
        let next = Task { await replacement.confirmFrames() }
        await server.waitForPing()
        server.send("pong")
        server.send("ready")
        #expect(try await replacement.receive() == .frame(.text("ready")))
        #expect(await next.value)
        await replacement.close(code: 1000, reason: "")
    }

    @Test(.timeLimit(.minutes(1)))
    func remoteCloseStopsFurtherPings() async throws {
        let server = try PingSocketServer(answersPings: false)
        defer { server.stop() }
        let session = URLSessionGatewayWebSocketSession(
            task: try await openTask(try await server.start()), pingIntervalMs: 0
        )
        let waiting = Task { await session.confirmFrames() }
        await server.waitForPing()
        server.dropConnections()
        _ = try? await session.receive()
        #expect(await waiting.value == false)
        #expect(await session.confirmFrames() == false)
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
