import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

private struct GatewayVectorsFile: Decodable {
    let binaryBuildCases: [BinaryBuildCase]
    let binaryParseCases: [BinaryParseCase]
    let textInputCases: [TextInputCase]
    let replies: ReplyCases
    let routeCases: [RouteCase]
    let linkCodeReplyCases: [LinkCodeReplyCase]
    let socketHeaderCases: [SocketHeaderCase]
    let accountCases: AccountCases
}

private struct BinaryBuildCase: Decodable {
    let kind: Int
    let id: String
    let payloadBase64: String
    let frameBase64: String
}

private struct BinaryParseCase: Decodable {
    let frameBase64: String
    let parsedFrame: ParsedBinaryFrame?
    let parsedInput: EncodedInput
    let inputFailures: [String]
}

private struct ParsedBinaryFrame: Decodable {
    let kind: Int
    let id: String
    let payloadBase64: String
}

private struct TextInputCase: Decodable {
    let text: String
    let parsed: EncodedInput
    let failures: [String]
}

private struct EncodedInput: Decodable {
    let kind: String
    let id: String?
    let method: String?
    let path: String?
    let query: [String: String]?
    let headers: [String: String]?
    let bodyText: String?
    let bodySizeBytes: Int64?
    let bodyBytes: Int?
    let headId: String?
    let headMethod: String?
    let headPath: String?
    let headQuery: [String: String]?
    let headHeaders: [String: String]?
    let bytesBase64: String?
    let bytes: Int64?
    let limit: String?
    let used: Int64?
    let allowed: Int64?
    let resetsInSeconds: Int64?
    let prefix: String?
    let isLinked: Bool?
}

private struct ReplyCases: Decodable {
    let normalFrames: [String]
    let emptyFrames: [String]
    let endOk: String
    let endFailed: String
    let binaryChunkBase64: String
}

private struct RouteCase: Decodable {
    let input: String
    let accepted: Bool
    let routedSample: String?
}

private struct LinkCodeReplyCase: Decodable {
    let status: Int
    let body: String
    let parsed: EncodedLinkCode
}

private struct EncodedLinkCode: Decodable {
    let kind: String
    let code: String?
    let expiresInSeconds: Int64?
    let wire: [String: JsonValue]
}

private struct SocketHeaderCase: Decodable {
    let inputAppVersion: String?
    let inputDeviceName: String?
    let appVersion: String?
    let deviceName: String?
    let pairs: [HeaderPair]
}

private struct HeaderPair: Decodable {
    let name: String
    let value: String
}

private struct AccountCases: Decodable {
    let accepted: [AcceptedAccount]
    let refused: [String]
}

private struct AcceptedAccount: Decodable {
    let input: String
    let expected: String
}

private final class FailureLog: @unchecked Sendable {
    private let lock = NSLock()
    private var messages: [String] = []

    func record(_ message: String) {
        lock.withLock {
            messages.append(message)
        }
    }

    func all() -> [String] {
        lock.withLock {
            messages
        }
    }
}

@Suite("Gateway codec and golden vectors")
struct GatewayCodecTests {
    private let requestId = "0123456789abcdef0123456789abcdef"

    private func assertInputMatches(_ actual: GatewayInput, expected: EncodedInput) throws {
        switch (actual, expected.kind) {
        case (.ignored, "ignored"), (.invalid, "invalid"):
            break
        case (.request(let req), "request"):
            #expect(req.id == expected.id)
            #expect(req.method == expected.method)
            #expect(req.path == expected.path)
            #expect(req.query == expected.query)
            #expect(req.headers == expected.headers)
            #expect(req.body.toText() == expected.bodyText)
            #expect(req.body.sizeBytes == expected.bodySizeBytes)
        case (.awaitsBody(let awaiting), "awaitsBody"):
            #expect(awaiting.bodyBytes == expected.bodyBytes)
            #expect(awaiting.head.id == expected.headId)
            #expect(awaiting.head.method == expected.headMethod)
            #expect(awaiting.head.path == expected.headPath)
            #expect(awaiting.head.query == expected.headQuery)
            #expect(awaiting.head.headers == expected.headHeaders)
        case (.body(let body), "body"):
            let expectedData = try #require(expected.bytesBase64.flatMap { Data(base64Encoded: $0) })
            #expect(body.id == expected.id)
            #expect(body.bytes == expectedData)
        case (.cancel(let id), "cancel"):
            #expect(id == expected.id)
        case (.credit(let id, let bytes), "credit"):
            #expect(id == expected.id)
            #expect(bytes == expected.bytes)
        case (.usageLimit(let limit), "usageLimit"):
            #expect(limit.limit.wireName == expected.limit)
            #expect(limit.used == expected.used)
            #expect(limit.allowed == expected.allowed)
            #expect(limit.resetsInSeconds == expected.resetsInSeconds)
        case (.route(let route, _), "route"):
            #expect(route.prefix == expected.prefix)
        case (.owner(let owner), "owner"):
            #expect(owner.isLinked == expected.isLinked)
        default:
            Issue.record("Input mismatch: actual=\(actual), expected=\(expected.kind)")
        }
    }

    @Test("Golden vectors from Kotlin match Swift gateway codecs")
    func goldenVectorsMatchKotlin() throws {
        let vectors = try VectorFiles.decode(GatewayVectorsFile.self, from: "gateway-frames.json")

        for item in vectors.binaryBuildCases {
            let kind = try #require(GatewayBinaryFrameKind.find(code: item.kind))
            let payload = try #require(Data(base64Encoded: item.payloadBase64))
            let expected = try #require(Data(base64Encoded: item.frameBase64))
            #expect(try GatewayBinaryFrame.build(kind: kind, id: item.id, payload: payload) == expected)
        }

        for item in vectors.binaryParseCases {
            let raw = try #require(Data(base64Encoded: item.frameBase64))
            let parsed = GatewayBinaryFrame.find(raw)
            if let expectedFrame = item.parsedFrame {
                let actualFrame = try #require(parsed)
                #expect(actualFrame.kind.rawValue == expectedFrame.kind)
                #expect(actualFrame.id == expectedFrame.id)
                #expect(actualFrame.payload == Data(base64Encoded: expectedFrame.payloadBase64))
            } else {
                #expect(parsed == nil)
            }
            let log = FailureLog()
            let input = GatewayInput.parseBinary(raw, recordFailure: log.record)
            try assertInputMatches(input, expected: item.parsedInput)
            #expect(log.all() == item.inputFailures)
        }

        for item in vectors.textInputCases {
            let log = FailureLog()
            let input = GatewayInput.parse(text: item.text, recordFailure: log.record)
            try assertInputMatches(input, expected: item.parsed)
            #expect(log.all() == item.failures)
        }

        let normal = GatewayReply.buildFrames(
            id: requestId,
            status: 200,
            headers: ["content-type": "application/json"],
            body: "hello é😀"
        )
        #expect(try normal.map { try JsonValue.parseData(Data($0.utf8)) } == vectors.replies.normalFrames.map { try JsonValue.parseData(Data($0.utf8)) })
        let empty = GatewayReply.buildFrames(id: requestId, status: 202, headers: [:], body: "")
        #expect(try empty.map { try JsonValue.parseData(Data($0.utf8)) } == vectors.replies.emptyFrames.map { try JsonValue.parseData(Data($0.utf8)) })
        #expect(try JsonValue.parseData(Data(GatewayReply.buildEnd(id: requestId, isFailed: false).utf8)) == JsonValue.parseData(Data(vectors.replies.endOk.utf8)))
        #expect(try JsonValue.parseData(Data(GatewayReply.buildEnd(id: requestId, isFailed: true).utf8)) == JsonValue.parseData(Data(vectors.replies.endFailed.utf8)))
        let binaryChunk = try GatewayReply.buildBinaryChunk(id: requestId, bytes: Data([0, 1, 255, 127, 128, 10]))
        #expect(binaryChunk == Data(base64Encoded: vectors.replies.binaryChunkBase64))

        for item in vectors.routeCases {
            let parsed = GatewayRoute.find(item.input)
            #expect((parsed != nil) == item.accepted)
            #expect(parsed?.buildRouted("link-token_1") == item.routedSample)
        }

        for item in vectors.linkCodeReplyCases {
            let parsed = GatewayLinkCode.parseReply(status: item.status, body: item.body)
            #expect(parsed.toWire() == item.parsed.wire)
            #expect(GatewayLinkCode.parseWire(item.parsed.wire) == parsed)
        }

        for item in vectors.socketHeaderCases {
            let headers = PhoneSocketHeaders.of(appVersion: item.inputAppVersion, deviceName: item.inputDeviceName)
            #expect(headers.appVersion == item.appVersion)
            #expect(headers.deviceName == item.deviceName)
            let pairs = headers.toPairs()
            #expect(pairs.count == item.pairs.count + 3)
            #expect(pairs.contains { $0.0 == "x-receptor-approval" && $0.1 == "1" })
            for (actual, expected) in zip(pairs, item.pairs) {
                #expect(actual.0 == expected.name && actual.1 == expected.value)
            }
            #expect(pairs.dropLast().last?.0 == "x-receptor-device-sets" && pairs.dropLast().last?.1 == "1")
            #expect(pairs.last?.0 == "receptor-platform" && pairs.last?.1 == "ios")
        }

        for item in vectors.accountCases.accepted {
            #expect(GatewayAccount.find(item.input)?.value == item.expected)
        }
        for refused in vectors.accountCases.refused {
            #expect(GatewayAccount.find(refused) == nil)
        }
        #expect(GatewayAccount.find(nil) == nil)
    }

    @Test("Oversize text and binary frames are refused and recorded once")
    func oversizeFramesAreRefused() {
        let log = FailureLog()
        let asciiBody = String(repeating: "x", count: GatewayInput.maxFrameBytes)
        let asciiFrame = "{\"t\":\"req\",\"id\":\"\(requestId)\",\"method\":\"POST\",\"path\":\"/mcp\",\"headers\":{},\"body\":\"\(asciiBody)\"}"
        #expect(GatewayInput.parse(text: asciiFrame, recordFailure: log.record) == .invalid)

        let multiByteBody = String(repeating: "é", count: GatewayInput.maxFrameBytes / 2)
        let multiByteFrame = "{\"t\":\"req\",\"id\":\"\(requestId)\",\"method\":\"POST\",\"path\":\"/mcp\",\"headers\":{},\"body\":\"\(multiByteBody)\"}"
        #expect(GatewayInput.parse(text: multiByteFrame, recordFailure: log.record) == .invalid)

        var binary = Data(repeating: 0, count: GatewayInput.maxFrameBytes + 1)
        binary[0] = GatewayBinaryFrameKind.requestBody.codeByte
        #expect(GatewayInput.parseBinary(binary, recordFailure: log.record) == .invalid)
        #expect(log.all() == ["Gateway frame too large", "Gateway frame too large", "Gateway frame too large"])
    }

    @Test("Reply chunking preserves surrogate pairs and enforces binary chunk limit")
    func replyChunkingAndBinaryLimit() throws {
        let boundaryBody = String(repeating: "a", count: GatewayReply.maxChunkUtf16Units - 1) + "😀b"
        let chunks = GatewayReply.splitIntoChunks(boundaryBody)
        #expect(chunks.count == 2)
        #expect(chunks[0].utf16.count == GatewayReply.maxChunkUtf16Units - 1)
        #expect(chunks[1] == "😀b")
        #expect(chunks.joined() == boundaryBody)

        let smallChunks = GatewayReply.splitIntoChunks("aaa😀b", maxCodeUnits: 4)
        #expect(smallChunks == ["aaa", "😀b"])

        let atCap = Data(repeating: 0x5a, count: GatewayReply.maxBinaryChunkBytes)
        let encoded = try GatewayReply.buildBinaryChunk(id: requestId, bytes: atCap)
        let parsed = try #require(GatewayBinaryFrame.find(encoded))
        #expect(parsed.kind == .replyBody && parsed.id == requestId && parsed.payload == atCap)

        #expect(throws: GatewayFrameError.binaryChunkTooLarge) {
            try GatewayReply.buildBinaryChunk(id: requestId, bytes: Data(count: GatewayReply.maxBinaryChunkBytes + 1))
        }
        for badId in ["", "0123", requestId.uppercased(), requestId + "0", String(repeating: "g", count: 32)] {
            #expect(throws: GatewayFrameError.invalidRequestId) {
                try GatewayBinaryFrame.build(kind: .replyBody, id: badId, payload: Data())
            }
        }
    }

    @Test("Request completion, usage limits and link code expiry behave as expected")
    func requestCompletionUsageLimitAndLinkCode() {
        let head = GatewayInput.Request(
            id: requestId,
            method: "PUT",
            path: "/u/tok",
            query: [:],
            headers: ["content-length": "3"],
            body: .text("")
        )
        let awaiting = GatewayInput.AwaitsBody(head: head, bodyBytes: 3)
        #expect(awaiting.complete(with: GatewayInput.Body(id: String(repeating: "f", count: 32), bytes: Data([1, 2, 3]))) == nil)
        #expect(awaiting.complete(with: GatewayInput.Body(id: requestId, bytes: Data([1, 2]))) == nil)
        let completed = awaiting.complete(with: GatewayInput.Body(id: requestId, bytes: Data([1, 2, 3])))
        #expect(completed?.body == .binary(Data([1, 2, 3])))
        #expect(completed?.findHeader("CONTENT-LENGTH") == "3")

        let limit = GatewayUsageLimit(limit: .bytesPerMonth, used: 5, allowed: 4, resetsInSeconds: 3)
        #expect(GatewayUsageLimit.find(fields: limit.toWire()) == limit)
        #expect(GatewayUsageLimit.find(fields: [:]) == nil)
        #expect(GatewayUsageLimit.find(fields: ["limit": .string("requests-per-day"), "used": .double(1.5), "allowed": .int(1), "resetsInSeconds": .int(1)]) == nil)

        let issued = GatewayLinkCode.Issued(code: "ABCD-EFGH-JKMN", expiresInSeconds: 600)
        #expect(issued.toExpiresAtMs(answeredAtMs: 1_000_000) == 1_600_000)
        #expect(issued.isBeforeExpiry(answeredAtMs: 1_000_000, nowMs: 1_599_999))
        #expect(!issued.isBeforeExpiry(answeredAtMs: 1_000_000, nowMs: 1_600_000))
    }
}
