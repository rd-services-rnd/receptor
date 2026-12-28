import Foundation
import Testing
@testable import ReceptorCore

@Suite("How deeply JSON may nest") struct JsonDepthTests {
    private static let deepest = 64
    private static let smallStackBytes = 512 * 1024

    private static func buildArrays(_ depth: Int) -> String {
        String(repeating: "[", count: depth) + String(repeating: "]", count: depth)
    }

    private static func buildObjects(_ depth: Int) -> String {
        String(repeating: "{\"a\":", count: depth) + "1" + String(repeating: "}", count: depth)
    }

    private static func buildDeepBody() -> String {
        String(repeating: "[", count: Int(GatewayBodyLimit.register.maxBytes))
    }

    private static func runOnSmallStack(_ work: @escaping @Sendable () -> Bool) async -> Bool {
        await withCheckedContinuation { continuation in
            let thread = Thread { continuation.resume(returning: work()) }
            thread.stackSize = smallStackBytes
            thread.start()
        }
    }

    @Test("JSON 64 levels deep is read and one level more is refused as invalid JSON")
    func valueLimit() throws {
        for build in [Self.buildArrays, Self.buildObjects] {
            #expect(throws: Never.self) { try JsonValue.parseData(Data(build(Self.deepest).utf8)) }
            #expect(throws: JsonValueError.invalidJson) { try JsonValue.parseData(Data(build(Self.deepest + 1).utf8)) }
        }
    }

    @Test("Signed statements have the same limit")
    func strictLimit() throws {
        #expect(throws: Never.self) { try StrictJson.parseObject(Data(Self.buildObjects(Self.deepest).utf8)) }
        #expect(throws: StrictJsonError.invalidJson) {
            try StrictJson.parseObject(Data(Self.buildObjects(Self.deepest + 1).utf8))
        }
        #expect(throws: StrictJsonError.invalidJson) {
            try StrictJson.parseObject(Data("{\"a\":\(Self.buildArrays(Self.deepest))}".utf8))
        }
    }

    @Test("Decoded JSON has the same limit")
    func decodedLimit() throws {
        for build in [Self.buildArrays, Self.buildObjects] {
            #expect(throws: Never.self) { try JSONDecoder().decode(JsonValue.self, from: Data(build(Self.deepest).utf8)) }
            #expect(throws: DecodingError.self) {
                try JSONDecoder().decode(JsonValue.self, from: Data(build(Self.deepest + 1).utf8))
            }
        }
    }

    @Test("Many shallow values side by side are still read")
    func wideJson() throws {
        let row = Self.buildArrays(Self.deepest - 1)
        let wide = "[" + Array(repeating: row, count: 200).joined(separator: ",") + "]"
        #expect(try JsonValue.parseData(Data(wide.utf8)).arrayValue?.count == 200)
    }

    @Test("A full-size nested registration body is refused on a small stack")
    func registrationBodyOnASmallStack() async {
        let body = Self.buildDeepBody()
        #expect(await Self.runOnSmallStack { ClientMetadataBody.parse(body, recordInputFailure: { _ in }) == .invalid })
    }

    @Test("Deep decoded JSON is refused on a small stack")
    func decodedJsonOnASmallStack() async {
        let body = Self.buildArrays(500)
        #expect(await Self.runOnSmallStack { (try? JSONDecoder().decode(JsonValue.self, from: Data(body.utf8))) == nil })
    }

    @Test("A paused phone or a closed pairing window answers a registration before its body is read")
    func registrationIsRefusedBeforeItsBodyIsRead() async throws {
        let paused = PhoneHttpHarness()
        paused.state.setGate("Receptor is paused")
        let closed = PhoneHttpHarness(isPairingOpen: false)
        for (harness, description) in [(paused, "Receptor is paused"), (closed, AuthServer.pairingClosed)] {
            let valid = "{\"redirect_uris\":[\"\(PhoneHttpHarness.redirect)\"]}"
            for body in [valid, "not json", Self.buildArrays(Self.deepest + 1)] {
                let response = try await harness.send("POST", "/register", body: body)
                #expect(response.status == 403)
                #expect(response.findHeader("Cache-Control") == "no-store")
                #expect(try response.parseJsonBody() == [
                    "error": .string("access_denied"), "error_description": .string(description),
                ])
            }
            #expect(harness.state.listFailures().isEmpty)
        }
    }
}
