import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

@Suite("Gateway protocol conformance")
struct GatewayProtocolTests {
    private let requestId = "0123456789abcdef0123456789abcdef"

    private func loadRelayDocument() throws -> RelayDocument {
        let thisFile = URL(fileURLWithPath: #filePath)
        let iosRoot = thisFile
            .deletingLastPathComponent()
            .deletingLastPathComponent()
            .deletingLastPathComponent()
        let url = iosRoot.appendingPathComponent("../../protocol/relay.json").standardizedFileURL
        let data = try Data(contentsOf: url)
        return try JSONDecoder().decode(RelayDocument.self, from: data)
    }

    private func sampleValues() -> [String: JsonValue] {
        [
            "id": .string(requestId),
            "ref": .string(requestId),
            "method": .string("POST"),
            "path": .string("/mcp"),
            "headers": .object([:]),
            "body": .string(""),
            "status": .int(200),
            "data": .string("x"),
            "limit": .string("requests-per-day"),
            "used": .int(1),
            "allowed": .int(2),
            "resetsInSeconds": .int(3),
            "prefix": .string("0123456789ab.\(String(repeating: "c", count: 32))."),
            "bodyBytes": .int(3),
            "bytes": .int(4096),
            "linked": .bool(false),
        ]
    }

    private func buildFrame(
        document: RelayDocument,
        type: String,
        missing: String? = nil,
        extra: [String] = []
    ) throws -> String {
        let contract = try #require(document.gateway.frames[type])
        let samples = sampleValues()
        var object: [String: JsonValue] = [
            document.gateway.frameField: .string(type),
        ]
        for field in contract.fields where field != missing {
            let value = try #require(samples[field])
            object[field] = value
        }
        for field in extra where field != missing {
            let value = try #require(samples[field])
            object[field] = value
        }
        let data = try JsonValue.object(object).toJsonData()
        return String(decoding: data, as: UTF8.self)
    }

    private func parseFrame(_ text: String) -> GatewayInput {
        GatewayInput.parse(text: text) { _ in }
    }

    @Test("Frame types and field name match relay.json")
    func frameTypesAndFieldNameMatchProtocol() throws {
        let document = try loadRelayDocument()
        #expect(GatewayConstants.frameField == document.gateway.frameField)
        #expect(Set(GatewayFrameType.allCases.map(\.wireName)) == Set(document.gateway.frames.keys))
    }

    @Test("Optional fields and pinned values match relay.json")
    func optionalFieldsAndPinnedValuesMatchProtocol() throws {
        let document = try loadRelayDocument()
        let allOptional = Set(document.gateway.frames.values.flatMap { $0.optionalFields ?? [] })
        #expect(allOptional == Set(["account", "bodyBytes", "connectionReady", "failed"]))
        #expect(document.gateway.frames["req"]?.optionalFields == [GatewayInput.bodyBytesField])
        #expect(document.gateway.frames["owner"]?.optionalFields == [GatewaySignIn.accountKey])
        #expect(document.gateway.frames["route"]?.optionalFields == [GatewayConstants.routeReadyField])
        #expect(document.gateway.frames["end"]?.optionalFields == [GatewayReply.endFailedField])

        let framesWithPinned = document.gateway.frames.filter { !($0.value.optionalFieldValues ?? [:]).isEmpty }
        #expect(Array(framesWithPinned.keys) == ["end"])
        #expect(framesWithPinned["end"]?.optionalFieldValues == [GatewayReply.endFailedField: true])

        for isFailed in [false, true] {
            let endJson = try JsonValue.parseData(Data(GatewayReply.buildEnd(id: requestId, isFailed: isFailed).utf8))
            let endFields = try #require(endJson.objectValue)
            if isFailed {
                #expect(endFields[GatewayReply.endFailedField] == .bool(true))
                #expect(Set(endFields.keys).subtracting([document.gateway.frameField]) == Set(["id", "failed"]))
            } else {
                #expect(endFields[GatewayReply.endFailedField] == nil)
                #expect(Set(endFields.keys).subtracting([document.gateway.frameField]) == Set(["id"]))
            }
        }
    }

    @Test("Binary frame kinds, header sizes and request body limits match relay.json")
    func binaryFramesAndBodyLimitsMatchProtocol() throws {
        let document = try loadRelayDocument()
        let binary = document.gateway.binaryFrames
        #expect(Set(binary.kinds.keys) == Set(["requestBody", "replyBody"]))
        #expect(binary.kinds["requestBody"]?.code == GatewayBinaryFrameKind.requestBody.rawValue)
        #expect(binary.kinds["replyBody"]?.code == GatewayBinaryFrameKind.replyBody.rawValue)
        #expect(binary.kinds["requestBody"]?.from == .relay)
        #expect(binary.kinds["replyBody"]?.from == .phone)
        #expect(binary.kindBytes + binary.idBytes == GatewayBinaryFrame.headerBytes)
        #expect(binary.idBytes == GatewayRequestId.byteCount)

        let maxBody = Int64(document.gateway.requestBodyMaxBytes)
        #expect(GatewayBodyLimit.mcp.maxBytes == maxBody)
        #expect(GatewayBodyLimit.gatewayUpload.maxBytes == maxBody)
    }

    @Test("Reply window, credit bounds, usage limits and request headers match relay.json")
    func replyWindowUsageLimitsAndHeadersMatchProtocol() throws {
        let document = try loadRelayDocument()
        let window = Int64(document.gateway.replyWindowBytes)
        #expect(GatewayReply.replyWindowBytes == window)

        let creditJson: (Int64) -> String = { bytes in
            let data = (try? JsonValue.object([
                document.gateway.frameField: .string("credit"),
                "id": .string(requestId),
                "bytes": .int(bytes),
            ]).toJsonData()) ?? Data()
            return String(decoding: data, as: UTF8.self)
        }
        #expect(parseFrame(creditJson(window)) == .credit(id: requestId, bytes: window))
        #expect(parseFrame(creditJson(1)) == .credit(id: requestId, bytes: 1))
        #expect(parseFrame(creditJson(window + 1)) == .invalid)
        #expect(parseFrame(creditJson(0)) == .invalid)

        #expect(Set(GatewayUsageLimitName.allCases.map(\.wireName)) == Set(document.gateway.usageLimits))
        #expect(GatewayInput.forwardedHeaders == Set(document.gateway.requestHeaders))
    }

    @Test("Phone-sent reply frames and relay-sent input frames match relay.json")
    func replyAndInputFramesMatchProtocol() throws {
        let document = try loadRelayDocument()
        let ended = GatewayReply.buildConnectionEnded(try ConnectionRef.parse(requestId))
        let sentFrames = try ([ended] + GatewayReply.buildFrames(id: requestId, status: 200, headers: [:], body: "x")).map {
            try #require(try JsonValue.parseData(Data($0.utf8)).objectValue)
        }
        var sentByType: [String: Set<String>] = [:]
        for object in sentFrames {
            let type = try #require(object[document.gateway.frameField]?.stringValue)
            sentByType[type] = Set(object.keys).subtracting([document.gateway.frameField])
        }
        let expectedPhoneFrames = document.gateway.frames
            .filter { $0.value.from == .phone }
            .mapValues { Set($0.fields) }
        #expect(sentByType == expectedPhoneFrames)

        let headFields = try #require(try JsonValue.parseData(Data(GatewayReply.buildHead(id: requestId, status: 200, headers: [:]).utf8)).objectValue)
        #expect(Set(headFields.keys).subtracting([document.gateway.frameField]) == Set(try #require(document.gateway.frames["head"]).fields))

        let reqWithBodyBytes = try buildFrame(document: document, type: "req", extra: document.gateway.frames["req"]?.optionalFields ?? [])
        if case .awaitsBody = parseFrame(reqWithBodyBytes) {} else {
            Issue.record("Expected req with bodyBytes to parse as awaitsBody")
        }
        let reqText = try buildFrame(document: document, type: "req")
        if case .request = parseFrame(reqText) {} else {
            Issue.record("Expected req without bodyBytes to parse as request")
        }

        for (type, contract) in document.gateway.frames {
            if contract.from == .relay {
                let valid = try buildFrame(document: document, type: type)
                let parsedValid = parseFrame(valid)
                #expect(parsedValid != .invalid && parsedValid != .ignored)
                for field in contract.fields {
                    let missingFieldFrame = try buildFrame(document: document, type: type, missing: field)
                    #expect(parseFrame(missingFieldFrame) == .invalid)
                }
            } else {
                let phoneFrame = try buildFrame(document: document, type: type)
                #expect(parseFrame(phoneFrame) == .ignored)
            }
        }
    }

    @Test("Phone routes, control calls, close code and socket headers match relay.json")
    func routesControlAndSocketHeadersMatchProtocol() throws {
        let document = try loadRelayDocument()
        let phoneRoutes = Set(
            GatewayPath.allCases.map { HttpRoute(method: $0.method, path: $0.path) }
                + FileLinkRoute.allCases.map { HttpRoute(method: $0.method, path: $0.template) }
        )
        #expect(phoneRoutes == Set(document.gateway.phoneRoutes))
        #expect(RelayControlConstants.phoneCalls == document.control.phoneCalls)
        #expect(document.control.phoneCalls.contains(HttpRoute(method: "POST", path: GatewayLinkCode.path)))
        #expect(RelayControlConstants.deletedCloseCode == document.control.deletedCloseCode)
        #expect(RelayControlConstants.phoneSocketHeaders == document.control.phoneSocketHeaders)
        #expect([PhoneSocketHeaders.appVersionHeader, PhoneSocketHeaders.deviceNameHeader] == document.control.phoneSocketHeaders)
    }
}
