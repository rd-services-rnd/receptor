import Foundation
import Testing
@testable import ReceptorCore
import ReceptorProtocol

@Suite struct PushWakePayloadTests {
    @Test(arguments: [PushWakeReport.wakeServed(wakeId: "wake-1"), .wakeFinished(wakeId: "wake-1", outcome: .served)])
    func onlyTheAlertForTheServedWakeIsRemoved(served: PushWakeReport) {
        let alert = Data(#"{"wake":"wake-1","wakeKind":"alert"}"#.utf8)
        let background = Data(#"{"wake":"wake-1","wakeKind":"background"}"#.utf8)
        let approval = Data("{}".utf8)
        #expect(served.dismisses(alert))
        #expect(!served.dismisses(approval))
        #expect(!served.dismisses(background))
        #expect(!served.dismisses(Data(#"{"wake":"wake-2","wakeKind":"alert"}"#.utf8)))
        for outcome: PushWakeOutcome in [.idle, .noData, .failed, .paused, .retired] {
            #expect(!PushWakeReport.wakeFinished(wakeId: "wake-1", outcome: outcome).dismisses(alert))
        }
    }

    @Test func wireNamesMatchProvisionalContractAndRelayDeletedCode() {
        #expect(PushWakeOpenWireNames.ProvisionalEndpoint.registerPushTokenMethod == "PUT")
        #expect(PushWakeOpenWireNames.ProvisionalEndpoint.unregisterPushTokenMethod == "DELETE")
        #expect(PushWakeOpenWireNames.ProvisionalEndpoint.pushTokenPath == "/v1/phone/push-token")
        #expect(PushWakeOpenWireNames.ProvisionalPushPlatform.ios == "ios")
        #expect(PushWakeOpenWireNames.ProvisionalSocketHeader.platform == "receptor-platform")
        #expect(PushWakeOpenWireNames.ProvisionalCloseCode.normalIdleClose == 1000)
        #expect(
            PushWakeOpenWireNames.ProvisionalCloseCode.relayDeletedClose
                == RelayControlConstants.deletedCloseCode
        )
        #expect(PushWakeOpenWireNames.ProvisionalCloseReason.idle == "idle")
        #expect(PushWakeOpenWireNames.ProvisionalCloseReason.backgroundBudget == "background-budget")
        #expect(PushWakeOpenWireNames.ProvisionalCloseReason.ownerPaused == "paused")
        #expect(PushWakeOpenWireNames.ProvisionalCloseReason.backgrounded == "backgrounded")
    }

    @Test func parsesSilentAlertAndTrimmedWakePayloads() {
        let silent = Data(#"{"aps":{"content-available":1},"wake":"wake-1"}"#.utf8)
        #expect(PushWakePayloadParser.find(from: silent) == PushWakeSignal(wakeId: "wake-1", kind: .background))

        let trimmed = Data(#"{"aps":{"content-available":1},"wake":"  wake_ABC-9  "}"#.utf8)
        #expect(PushWakePayloadParser.find(from: trimmed) == PushWakeSignal(wakeId: "wake_ABC-9", kind: .background))

        let alert = Data(#"{"aps":{"alert":{"title":"Receptor"}},"wake":"wake-2","wakeKind":"alert"}"#.utf8)
        #expect(PushWakePayloadParser.find(from: alert) == PushWakeSignal(wakeId: "wake-2", kind: .alert))

        let explicitBackground = Data(#"{"aps":{},"wake":"w","wakeKind":"background"}"#.utf8)
        #expect(
            PushWakePayloadParser.find(from: explicitBackground)
                == PushWakeSignal(wakeId: "w", kind: .background)
        )

        let maxLenWake = String(repeating: "a", count: 128)
        let maxPayload = Data(#"{"aps":{"content-available":1},"wake":"\#(maxLenWake)"}"#.utf8)
        #expect(
            PushWakePayloadParser.find(from: maxPayload)
                == PushWakeSignal(wakeId: maxLenWake, kind: .background)
        )
    }

    @Test func payloadFieldNamesMatchTheRelay() throws {
        let path = URL(fileURLWithPath: #filePath).appendingPathComponent("../../../../../protocol/relay.json").standardizedFileURL
        let relay = try JsonValue.parseData(Data(contentsOf: path))
        typealias Field = PushWakeOpenWireNames.ProvisionalApnsPayloadField
        #expect(relay["pushWake"]?["payloadFields"] == .object([
            "aps": .string(Field.aps), "contentAvailable": .string(Field.contentAvailable),
            "wake": .string(Field.wake), "wakeKind": .string(Field.wakeKind), "sentAtMs": .string(Field.sentAtMs),
        ]))
    }

    @Test func aCardStartIsNeverReadFromAnOrdinaryPush() {
        let push = Data(#"{"aps":{"content-available":1},"wake":"w","wakeKind":"liveactivity"}"#.utf8)
        #expect(PushWakePayloadParser.find(from: push) == nil)
    }

    @Test func theActivityTokenCallAndTheStartMatchTheRelay() throws {
        let path = URL(fileURLWithPath: #filePath).appendingPathComponent("../../../../../protocol/relay.json").standardizedFileURL
        let pushWake = try #require(JsonValue.parseData(Data(contentsOf: path))["pushWake"])
        let start = try #require(pushWake["activityStart"])
        typealias Endpoint = PushWakeOpenWireNames.ProvisionalEndpoint
        typealias Field = PushWakeOpenWireNames.ActivityStart
        #expect(pushWake["phoneCalls"] == .array([PushTokenKind.device, .activity].flatMap { kind in
            [Endpoint.registerPushTokenMethod, Endpoint.unregisterPushTokenMethod].map {
                .object(["method": .string($0), "path": .string(kind.path)])
            }
        }))
        #expect(pushWake["wakeKinds"] == .array(PushWakeOpenWireNames.ProvisionalWakeKind.allCases.map { .string($0.rawValue) }))
        let registration = try #require(PushTokenRegistration.parse(
            kind: .activity, apnsTokenHex: String(repeating: "ab", count: 80), environment: .production, bundleId: "app.receptor.ios"
        ))
        let tokenFields = try #require(pushWake["activityTokenFields"]?.arrayValue).compactMap(\.stringValue)
        #expect(Set(registration.toJsonObject().keys) == Set(tokenFields))
        #expect(registration.toJsonObject()["activityToken"] == .string(String(repeating: "ab", count: 80)))
        #expect(start["attributesType"] == .string(Field.attributesType))
        #expect(start["attributeFields"] == .array([Field.wakeId, Field.sentAtMs, Field.deadlineMs].map { .string($0) }))
        #expect(start["contentState"] == .object([Field.phase: .string(WakeCardState.Phase.connecting.rawValue)]))
    }

    @Test func anActivityTokenMayBeLongerThanADeviceToken() {
        let long = String(repeating: "ab", count: 200)
        #expect(PushTokenRegistration.parse(kind: .activity, apnsTokenHex: long, environment: .sandbox, bundleId: "b") != nil)
        #expect(PushTokenRegistration.parse(kind: .device, apnsTokenHex: long, environment: .sandbox, bundleId: "b") == nil)
        #expect(PushTokenRegistration.parse(kind: .activity, apnsTokenHex: long + long, environment: .sandbox, bundleId: "b") == nil)
    }

    @Test func theSendTimeIsReadWithoutChangingWhichWakeItIs() {
        let timed = Data(#"{"aps":{"content-available":1},"wake":"w","wakeKind":"alert","sentAtMs":1700000000123}"#.utf8)
        #expect(PushWakePayloadParser.findSentAtMs(from: timed) == 1_700_000_000_123)
        #expect(PushWakePayloadParser.find(from: timed) == PushWakeSignal(wakeId: "w", kind: .alert))
        #expect(PushWakeReport.wakeFinished(wakeId: "w", outcome: .served).dismisses(timed))
        for raw in [#"{"wake":"w"}"#, #"{"sentAtMs":"1700000000123"}"#, #"{"sentAtMs":0}"#, #"{"sentAtMs":-5}"#, #"{"sentAtMs":1.5}"#, "[]", ""] {
            #expect(PushWakePayloadParser.findSentAtMs(from: Data(raw.utf8)) == nil, "Expected no send time for: \(raw)")
        }
    }

    @Test func rejectsMalformedWakeIdsMissingFieldsAndInvalidWakeKinds() {
        let tooLong = String(repeating: "a", count: 129)
        let invalidPayloads = [
            "",
            "{",
            "[]",
            #""wake""#,
            #"{"aps":{"content-available":1}}"#,
            #"{"aps":{"content-available":1},"wake":null}"#,
            #"{"aps":{"content-available":1},"wake":123}"#,
            #"{"aps":{"content-available":1},"wake":""}"#,
            #"{"aps":{"content-available":1},"wake":"   "}"#,
            #"{"aps":{"content-available":1},"wake":"wake 1"}"#,
            #"{"aps":{"content-available":1},"wake":"wake\t1"}"#,
            #"{"aps":{"content-available":1},"wake":"wake\n1"}"#,
            #"{"aps":{"content-available":1},"wake":"wake\u0007"}"#,
            #"{"aps":{"content-available":1},"wake":"wake-é"}"#,
            #"{"aps":{"content-available":1},"wake":"\#(tooLong)"}"#,
            #"{"aps":{"content-available":1},"wake":"wake-1","wakeKind":"silent"}"#,
            #"{"aps":{"content-available":1},"wake":"wake-1","wakeKind":""}"#,
            #"{"aps":{"content-available":1},"wake":"wake-1","wakeKind":null}"#,
            #"{"aps":{"content-available":1},"wake":"wake-1","wakeKind":1}"#,
            #"{"aps":{"content-available":1},"wake":"wake-1","wakeKind":true}"#,
            #"{"wake":"wake-1"}"#,
            #"{"aps":"bad","wake":"wake-1"}"#,
            #"{"aps":{"content-available":0},"wake":"wake-1"}"#,
            #"{"aps":{"content-available":true},"wake":"wake-1"}"#,
            #"{"aps":{"content-available":"1"},"wake":"wake-1"}"#,
            #"{"aps":{"content-available":1.0},"wake":"wake-1"}"#,
        ]
        for raw in invalidPayloads {
            #expect(
                PushWakePayloadParser.find(from: Data(raw.utf8)) == nil,
                "Expected rejection for: \(raw)"
            )
        }
    }

    @Test func parsesAndSerializesPushTokenRegistration() throws {
        let upperHex64 = String(repeating: "AB", count: 32)
        let parsed = PushTokenRegistration.parse(
            apnsTokenHex: upperHex64,
            environment: .sandbox,
            bundleId: "  app.receptor.ios  "
        )
        #expect(parsed != nil)
        #expect(parsed?.apnsTokenHex == upperHex64.lowercased())
        #expect(parsed?.environment == .sandbox)
        #expect(parsed?.bundleId == "app.receptor.ios")

        let json = parsed?.toJsonObject()
        #expect(json?["platform"] == .string("ios"))
        #expect(json?["apnsToken"] == .string(upperHex64.lowercased()))
        #expect(json?["apnsEnv"] == .string("sandbox"))
        #expect(json?["bundleId"] == .string("app.receptor.ios"))

        let encoded = try JsonValue.object(json ?? [:]).toJsonData()
        let reparsed = try JsonValue.parseData(encoded)
        #expect(reparsed["platform"] == .string("ios"))
        #expect(reparsed["apnsEnv"] == .string("sandbox"))

        let maxHex256 = String(repeating: "0f", count: 128)
        #expect(
            PushTokenRegistration.parse(
                apnsTokenHex: maxHex256,
                environment: .production,
                bundleId: "app.receptor.ios"
            ) != nil
        )
    }

    @Test func rejectsInvalidPushTokenRegistrations() {
        let valid64 = String(repeating: "aa", count: 32)
        #expect(PushTokenRegistration.parse(apnsTokenHex: String(repeating: "a", count: 62), environment: .production, bundleId: "app.receptor.ios") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: String(repeating: "a", count: 65), environment: .production, bundleId: "app.receptor.ios") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: String(repeating: "a", count: 258), environment: .production, bundleId: "app.receptor.ios") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: String(repeating: "zz", count: 32), environment: .production, bundleId: "app.receptor.ios") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: " \(valid64.dropFirst())", environment: .production, bundleId: "app.receptor.ios") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: valid64, environment: .production, bundleId: "") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: valid64, environment: .production, bundleId: "   ") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: valid64, environment: .production, bundleId: "app receptor") == nil)
        #expect(PushTokenRegistration.parse(apnsTokenHex: valid64, environment: .production, bundleId: "app\nreceptor") == nil)
    }
}
