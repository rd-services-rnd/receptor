import Foundation
import Testing
@testable import ReceptorCore

private actor SendProgress {
    private var sentBytes: Int64 = 0
    private var sentCount = 0

    func record(bytes: Int64) {
        sentBytes += bytes
        sentCount += 1
    }

    func totalBytes() -> Int64 {
        sentBytes
    }

    func totalCount() -> Int {
        sentCount
    }
}

@Suite("Reply credit pacing")
struct ReplyCreditTests {
    private let window = GatewayReply.replyWindowBytes
    private let frameBytes: Int64 = 256 * 1024

    @Test("The first window may be sent without any credit")
    func firstWindowSentWithoutCredit() async throws {
        let credit = ReplyCredit()
        var sent: Int64 = 0
        while sent < window {
            try await credit.take(frameBytes)
            sent += frameBytes
        }
        #expect(sent == window)
        #expect(await credit.currentAllowanceBytes == 0)
    }

    @Test("The sender waits once a window is unacknowledged and goes on when credit comes")
    func senderWaitsAndResumesWhenCreditArrives() async throws {
        let credit = ReplyCredit()
        let progress = SendProgress()
        let sender = Task {
            for _ in 0..<8 {
                try await credit.take(frameBytes)
                await progress.record(bytes: frameBytes)
            }
        }
        await credit.waitForBlockedSender()
        #expect(await progress.totalCount() == 4)
        #expect(await credit.waiterCount == 1)
        #expect(await progress.totalBytes() == window)

        await credit.grant(frameBytes)
        await credit.waitForBlockedSender()
        #expect(await progress.totalCount() == 5)
        #expect(await credit.waiterCount == 1)
        #expect(await progress.totalBytes() == window + frameBytes)

        await credit.grant(3 * frameBytes)
        try await sender.value
        #expect(await progress.totalBytes() == window + 4 * frameBytes)
        #expect(await credit.waiterCount == 0)
    }

    @Test("A frame may take the sender past the window by its own size, and then it waits")
    func frameMayTakeSenderPastWindowThenWait() async throws {
        let credit = ReplyCredit()
        let progress = SendProgress()
        let chunk = window - 1
        let sender = Task {
            for _ in 0..<3 {
                try await credit.take(chunk)
                await progress.record(bytes: chunk)
            }
        }
        await credit.waitForBlockedSender()
        #expect(await progress.totalCount() == 2)
        #expect(await credit.waiterCount == 1)
        #expect(await progress.totalBytes() == 2 * chunk)

        await credit.grant(2 * window)
        try await sender.value
        #expect(await progress.totalCount() == 3)
        #expect(await progress.totalBytes() == 3 * chunk)
    }

    @Test("Credit that comes before it is needed is kept")
    func preGrantedCreditIsKept() async throws {
        let credit = ReplyCredit()
        await credit.grant(window)
        var sent: Int64 = 0
        for _ in 0..<8 {
            try await credit.take(frameBytes)
            sent += frameBytes
        }
        #expect(sent == 2 * window)
        #expect(await credit.currentAllowanceBytes == 0)
    }

    @Test("A sender that waits for credit that never comes ends when it is cancelled")
    func waitingSenderEndsCleanlyWhenCancelled() async throws {
        let credit = ReplyCredit()
        let sender = Task {
            while true {
                try await credit.take(frameBytes)
            }
        }
        await credit.waitForBlockedSender()
        sender.cancel()
        do {
            try await sender.value
            Issue.record("Expected CancellationError")
        } catch is CancellationError {
        }
        #expect(await credit.waiterCount == 0)
    }

    @Test("Text is taken by its UTF-8 bytes")
    func textIsTakenByUtf8Bytes() async throws {
        let credit = ReplyCredit()
        let progress = SendProgress()
        let text = String(repeating: "é", count: Int(window) / 4)
        let sender = Task {
            for _ in 0..<10 {
                try await credit.takeText(text)
                await progress.record(bytes: 1)
            }
        }
        await credit.waitForBlockedSender()
        #expect(await progress.totalCount() == 2)
        #expect(await credit.waiterCount == 1)
        sender.cancel()
        _ = await sender.result
        #expect(await progress.totalCount() == 2)
        #expect(await credit.waiterCount == 0)
    }
}
