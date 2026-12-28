import Foundation
import Testing
@testable import Receptor

struct WebSocketClosingTests {
    @Test func aCloseFrameAndTaskCompletionReleaseTheSameWaitOnce() async throws {
        let url = try #require(URL(string: "wss://example.invalid"))
        let task = URLSession.shared.webSocketTask(with: url)
        let opening = WebSocketOpening()
        opening.urlSession(.shared, webSocketTask: task, didCloseWith: .normalClosure, reason: nil)
        opening.urlSession(.shared, task: task, didCompleteWithError: nil)
        let start = ContinuousClock.now
        await opening.waitForCompletion()
        #expect(start.duration(to: .now) < .milliseconds(400))
    }

    @Test func closeWaitsForCompletionButHasALimit() async throws {
        let url = try #require(URL(string: "wss://example.invalid"))
        let task = URLSession.shared.webSocketTask(with: url)
        let opening = WebSocketOpening()
        task.delegate = opening
        let session = URLSessionGatewayWebSocketSession(task: task, pingIntervalMs: 0)
        task.delegate = nil
        let start = ContinuousClock.now
        await session.close(code: 1000, reason: "idle")
        #expect(start.duration(to: .now) >= .milliseconds(400))
        #expect(start.duration(to: .now) < .seconds(3))
        withExtendedLifetime(opening) {}
    }
}
