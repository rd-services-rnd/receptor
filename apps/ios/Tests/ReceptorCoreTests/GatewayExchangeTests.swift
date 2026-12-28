import Foundation
import Testing
@testable import ReceptorCore

private actor FrameRecorder {
    private var frames: [GatewayFrame] = []
    private var waiters: [(predicate: @Sendable ([GatewayFrame]) -> Bool, continuation: CheckedContinuation<Void, Never>)] = []

    func append(_ frame: GatewayFrame) {
        frames.append(frame)
        var remaining: [(predicate: @Sendable ([GatewayFrame]) -> Bool, continuation: CheckedContinuation<Void, Never>)] = []
        for waiter in waiters {
            if waiter.predicate(frames) {
                waiter.continuation.resume()
            } else {
                remaining.append(waiter)
            }
        }
        waiters = remaining
    }

    func all() -> [GatewayFrame] {
        frames
    }

    func textObjects() throws -> [[String: JsonValue]] {
        var result: [[String: JsonValue]] = []
        for frame in frames {
            if case .text(let text) = frame,
               let obj = try JsonValue.parseData(Data(text.utf8)).objectValue {
                result.append(obj)
            }
        }
        return result
    }

    func binaryPayloads() -> Data {
        var out = Data()
        for frame in frames {
            if case .binary(let raw) = frame,
               let parsed = GatewayBinaryFrame.find(raw) {
                out.append(parsed.payload)
            }
        }
        return out
    }

    func binaryCount() -> Int {
        frames.reduce(0) { count, frame in
            if case .binary = frame { return count + 1 }
            return count
        }
    }

    func waitUntil(_ predicate: @Sendable @escaping ([GatewayFrame]) -> Bool) async {
        if predicate(frames) {
            return
        }
        await withCheckedContinuation { continuation in
            waiters.append((predicate, continuation))
        }
    }
}

private actor PullCounter {
    private var count = 0

    func next() -> Int {
        count += 1
        return count
    }
}

private enum StreamTestError: Error {
    case truncated
}

@Suite("GatewayExchange")
struct GatewayExchangeTests {
    private let requestId = "0123456789abcdef0123456789abcdef"
    private let window = GatewayReply.replyWindowBytes
    private let chunk = Int64(GatewayReply.maxBinaryChunkBytes)

    private func makeExchange(
        method: String = "GET",
        path: String = "/f/token/file.bin",
        query: [String: String] = [:],
        headers: [String: String] = [:],
        body: GatewayBody = .text("")
    ) -> (GatewayExchange, ReplyCredit, FrameRecorder) {
        let credit = ReplyCredit()
        let recorder = FrameRecorder()
        let request = GatewayInput.Request(
            id: requestId,
            method: method,
            path: path,
            query: query,
            headers: headers,
            body: body
        )
        let exchange = GatewayExchange(request: request, credit: credit) { frame in
            await recorder.append(frame)
        }
        return (exchange, credit, recorder)
    }

    @Test("Request accessors and body limits work")
    func requestAccessorsAndBodyLimits() {
        let (exchange, _, _) = makeExchange(
            method: "POST",
            path: "/mcp",
            query: ["a": "1"],
            headers: ["content-type": "application/json", "content-length": "12"],
            body: .text("{\"ok\":true}")
        )
        #expect(exchange.findHeader("Content-Type") == "application/json")
        #expect(exchange.queryParameters() == ["a": "1"])
        #expect(exchange.declaredBodyBytes() == 12)
        #expect(exchange.receiveRawBody() == Data("{\"ok\":true}".utf8))
        #expect(exchange.receiveBody(limit: .mcp) == .text("{\"ok\":true}"))
        let oversized = String(repeating: "a", count: Int(GatewayBodyLimit.narrow.maxBytes) + 1)
        let (bigExchange, _, _) = makeExchange(body: .text(oversized))
        #expect(bigExchange.receiveBody(limit: .narrow) == .tooLarge)
    }

    @Test("JSON, redirect, empty and tooLarge replies format headers and bodies")
    func standardRepliesFormatHeadersAndBodies() async throws {
        let (jsonEx, _, jsonRec) = makeExchange()
        try await jsonEx.respond(.json(status: 201, body: ["ok": .bool(true)], headers: ["X-Custom": "Val", "Content-Type": "text/plain"]))
        let jsonTexts = try await jsonRec.textObjects()
        #expect(jsonTexts.map { $0["t"]?.stringValue } == ["head", "chunk", "end"])
        #expect(jsonTexts[0]["status"]?.intValue == 201)
        #expect(jsonTexts[0]["headers"]?["x-custom"]?.stringValue == "Val")
        #expect(jsonTexts[0]["headers"]?["content-type"]?.stringValue == "application/json")
        #expect(jsonTexts[1]["data"]?.stringValue == "{\"ok\":true}")

        let (redirEx, _, redirRec) = makeExchange()
        try await redirEx.respond(.redirect(location: "https://example.test/next"))
        let redirTexts = try await redirRec.textObjects()
        #expect(redirTexts[0]["status"]?.intValue == 302)
        #expect(redirTexts[0]["headers"]?["location"]?.stringValue == "https://example.test/next")

        let (emptyEx, _, emptyRec) = makeExchange()
        try await emptyEx.respond(.empty(status: 202))
        let emptyTexts = try await emptyRec.textObjects()
        #expect(emptyTexts.map { $0["t"]?.stringValue } == ["head", "end"])
        #expect(emptyTexts[0]["status"]?.intValue == 202)

        let (tooLargeEx, _, tooLargeRec) = makeExchange()
        try await tooLargeEx.respond(.tooLarge)
        let tooLargeTexts = try await tooLargeRec.textObjects()
        #expect(tooLargeTexts[0]["status"]?.intValue == 413)
        #expect(tooLargeTexts[1]["data"]?.stringValue == GatewayHttpReplyConstants.tooLargeText)
    }

    @Test("Text reply paces chunks across 1 MiB window and finishes when credit arrives")
    func textReplyCreditPacing() async throws {
        let (exchange, credit, recorder) = makeExchange()
        let body = String(repeating: "é", count: GatewayReply.maxChunkUtf16Units * 3)
        let task = Task {
            try await exchange.respond(.text(status: 200, contentType: "text/plain", body: body))
        }
        await recorder.waitUntil { frames in
            frames.count == 3
        }
        await credit.waitForBlockedSender()
        #expect(await credit.waiterCount == 1)
        let partial = try await recorder.textObjects()
        #expect(partial.map { $0["t"]?.stringValue } == ["head", "chunk", "chunk"])

        await credit.grant(window)
        try await task.value
        let complete = try await recorder.textObjects()
        #expect(complete.map { $0["t"]?.stringValue } == ["head", "chunk", "chunk", "chunk", "end"])
    }

    @Test("Binary stream slices chunks, stops at window, and resumes one frame per grant")
    func binaryStreamSlicingAndCreditPacing() async throws {
        let (exchange, credit, recorder) = makeExchange()
        let totalSize = 3 * 1024 * 1024
        var bytes = [UInt8](repeating: 0, count: totalSize)
        for index in bytes.indices {
            bytes[index] = UInt8(truncatingIfNeeded: index &* 31)
        }
        let expected = Data(bytes)
        let stream = AsyncThrowingStream<Data, any Error> { continuation in
            let half = totalSize / 2
            continuation.yield(Data(bytes[0..<half]))
            continuation.yield(Data(bytes[half..<totalSize]))
            continuation.finish()
        }
        let task = Task {
            try await exchange.respondBinaryStream(
                headers: ["Content-Type": "application/octet-stream"],
                sizeBytes: Int64(totalSize),
                chunks: stream
            )
        }
        let windowFrames = Int(window / chunk)
        await recorder.waitUntil { frames in
            frames.filter { if case .binary = $0 { return true }; return false }.count == windowFrames
        }
        await credit.waitForBlockedSender()
        #expect(await credit.waiterCount == 1)
        #expect(await recorder.binaryPayloads().count == Int(window))
        #expect(try await recorder.textObjects().map { $0["t"]?.stringValue } == ["head"])

        await credit.grant(chunk)
        await recorder.waitUntil { frames in
            frames.filter { if case .binary = $0 { return true }; return false }.count == windowFrames + 1
        }
        await credit.waitForBlockedSender()
        #expect(await credit.waiterCount == 1)
        #expect(try await recorder.textObjects().map { $0["t"]?.stringValue } == ["head"])

        await credit.grant(window)
        await credit.grant(window)
        try await task.value
        #expect(await recorder.binaryPayloads() == expected)
        let texts = try await recorder.textObjects()
        #expect(texts.map { $0["t"]?.stringValue } == ["head", "end"])
        #expect(texts.last?["failed"] == nil)
    }

    @Test("Binary stream cancelled while waiting for credit sends no end frame")
    func binaryStreamCancellationSendsNoEnd() async throws {
        let (exchange, credit, recorder) = makeExchange()
        let bigChunk = Data(repeating: 7, count: 3 * 1024 * 1024)
        let stream = AsyncThrowingStream<Data, any Error> { continuation in
            continuation.yield(bigChunk)
            continuation.finish()
        }
        let task = Task {
            try await exchange.respondBinaryStream(headers: [:], sizeBytes: Int64(bigChunk.count), chunks: stream)
        }
        let windowFrames = Int(window / chunk)
        await recorder.waitUntil { frames in
            frames.filter { if case .binary = $0 { return true }; return false }.count == windowFrames
        }
        await credit.waitForBlockedSender()
        #expect(await credit.waiterCount == 1)
        task.cancel()
        do {
            try await task.value
            Issue.record("Expected CancellationError")
        } catch is CancellationError {
        }
        let texts = try await recorder.textObjects()
        #expect(texts.map { $0["t"]?.stringValue } == ["head"])
    }

    @Test("A pulled stream cancelled between chunks sends no normal end")
    func pulledStreamCancelledBetweenChunksSendsNoEnd() async throws {
        let (exchange, _, recorder) = makeExchange()
        let first = Data(repeating: 7, count: 100)
        let pulls = PullCounter()
        let stream = AsyncThrowingStream<Data, any Error> {
            guard await pulls.next() > 1 else {
                return first
            }
            while !Task.isCancelled {
                await Task.yield()
            }
            return nil
        }
        let task = Task {
            try await exchange.respondBinaryStream(headers: [:], sizeBytes: 200, chunks: stream)
        }
        await recorder.waitUntil { frames in frames.count == 2 }
        task.cancel()
        await #expect(throws: CancellationError.self) { try await task.value }
        #expect(try await recorder.textObjects().map { $0["t"]?.stringValue } == ["head"])
    }

    @Test("A stream that ends early or runs long never sends a normal end", arguments: [99, 101])
    func streamOfTheWrongLengthSendsNoNormalEnd(actualBytes: Int) async throws {
        let (exchange, _, recorder) = makeExchange()
        let stream = AsyncThrowingStream<Data, any Error> { continuation in
            continuation.yield(Data(repeating: 1, count: actualBytes))
            continuation.finish()
        }
        await #expect(throws: GatewayReplyCutOff.self) {
            try await exchange.respondBinaryStream(headers: [:], sizeBytes: 100, chunks: stream)
        }
        let texts = try await recorder.textObjects()
        #expect(texts.map { $0["t"]?.stringValue } == ["head"])
        #expect(texts.first?["headers"]?["content-length"]?.stringValue == "100")
        #expect(await recorder.binaryPayloads().count <= 100)
    }

    @Test("Stream error after head sends no normal end and respondFailed sends failed end")
    func failureAfterHeadAndBeforeHead() async throws {
        let (startedEx, _, startedRec) = makeExchange()
        let failingStream = AsyncThrowingStream<Data, any Error> { continuation in
            continuation.yield(Data(repeating: 9, count: 100))
            continuation.finish(throwing: StreamTestError.truncated)
        }
        do {
            try await startedEx.respondBinaryStream(headers: [:], sizeBytes: 200, chunks: failingStream)
            Issue.record("Expected stream error")
        } catch StreamTestError.truncated {
        }
        #expect(try await startedRec.textObjects().map { $0["t"]?.stringValue } == ["head"])
        try await startedEx.respondFailed()
        let afterFailTexts = try await startedRec.textObjects()
        #expect(afterFailTexts.map { $0["t"]?.stringValue } == ["head", "end"])
        #expect(afterFailTexts.last?["failed"]?.boolValue == true)

        let (freshEx, _, freshRec) = makeExchange()
        try await freshEx.respondFailed()
        let beforeHeadTexts = try await freshRec.textObjects()
        #expect(beforeHeadTexts.map { $0["t"]?.stringValue } == ["head", "chunk", "end"])
        #expect(beforeHeadTexts[0]["status"]?.intValue == 500)
        #expect(beforeHeadTexts[0]["headers"]?["content-type"]?.stringValue == "text/plain")
        #expect(beforeHeadTexts[1]["data"]?.stringValue == GatewayHttpReplyConstants.failedText)
        #expect(beforeHeadTexts[2]["failed"] == nil)
    }

    @Test("SSE event stream sends expected headers, message frames, and end")
    func sseEventStreamFraming() async throws {
        let (exchange, _, recorder) = makeExchange()
        try await exchange.respondEventStream { emit in
            try await emit(["n": .int(1)])
            try await emit(["n": .int(2)])
        }
        let texts = try await recorder.textObjects()
        #expect(texts.map { $0["t"]?.stringValue } == ["head", "chunk", "chunk", "end"])
        #expect(texts[0]["status"]?.intValue == 200)
        #expect(texts[0]["headers"]?["content-type"]?.stringValue == "text/event-stream")
        #expect(texts[0]["headers"]?["cache-control"]?.stringValue == "no-cache")
        #expect(texts[1]["data"]?.stringValue == "event: message\ndata: {\"n\":1}\n\n")
        #expect(texts[2]["data"]?.stringValue == "event: message\ndata: {\"n\":2}\n\n")
    }
}
