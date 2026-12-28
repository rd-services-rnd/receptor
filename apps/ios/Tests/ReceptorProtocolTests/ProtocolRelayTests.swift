import Foundation
import Testing
@testable import ReceptorProtocol

@Suite("Protocol relay")
struct ProtocolRelayTests {
    @Test("Gateway frames and binary headers match relay.json")
    func gatewayFramesMatchProtocolFile() throws {
        let document = try ProtocolFiles.decode(RelayDocument.self, from: "relay.json")
        #expect(GatewayConstants.frameField == document.gateway.frameField)
        #expect(Set(GatewayFrameType.allCases.map(\.rawValue)) == Set(document.gateway.frames.keys))
        for (wireName, frame) in document.gateway.frames {
            let frameType = try #require(GatewayFrameType.find(wireName: wireName))
            #expect(frameType.wireName == wireName)
            #expect(frameType.sender == frame.from)
        }

        let framesWithOptionalValues = document.gateway.frames.filter { !($0.value.optionalFieldValues ?? [:]).isEmpty }
        #expect(framesWithOptionalValues.count == 1)
        #expect(framesWithOptionalValues.keys.contains(GatewayFrameType.end.rawValue))
        #expect(document.gateway.frames[GatewayFrameType.end.rawValue]?.optionalFields?.contains(GatewayConstants.endFailedField) == true)
        #expect(document.gateway.frames[GatewayFrameType.end.rawValue]?.optionalFieldValues?[GatewayConstants.endFailedField] == true)
        #expect(document.gateway.frames[GatewayFrameType.request.rawValue]?.optionalFields?.contains(GatewayConstants.requestBodyBytesField) == true)
        #expect(document.gateway.frames[GatewayFrameType.owner.rawValue]?.fields.contains(GatewayConstants.ownerLinkedField) == true)

        #expect(GatewayBinaryFrameHeader.kindBytes == document.gateway.binaryFrames.kindBytes)
        #expect(GatewayBinaryFrameHeader.idBytes == document.gateway.binaryFrames.idBytes)
        #expect(GatewayBinaryFrameHeader.totalBytes == document.gateway.binaryFrames.kindBytes + document.gateway.binaryFrames.idBytes)
        #expect(Set(GatewayBinaryFrameKind.allCases.map(\.wireName)) == Set(document.gateway.binaryFrames.kinds.keys))
        for (name, kindContract) in document.gateway.binaryFrames.kinds {
            let kind = try #require(GatewayBinaryFrameKind.find(code: kindContract.code))
            #expect(kind.wireName == name)
            #expect(kind.sender == kindContract.from)
            #expect(kind.codeByte == UInt8(kindContract.code))
        }
    }

    @Test("Gateway constants, control calls, updates and narrowing match relay.json")
    func gatewayControlUpdatesAndNarrowingMatchProtocolFile() throws {
        let document = try ProtocolFiles.decode(RelayDocument.self, from: "relay.json")
        #expect(GatewayConstants.requestBodyMaxBytes == document.gateway.requestBodyMaxBytes)
        #expect(GatewayConstants.replyWindowBytes == document.gateway.replyWindowBytes)
        #expect(GatewayConstants.bytesPerMegabyte == document.gateway.bytesPerMegabyte)
        #expect(GatewayConstants.uploadLimitText == document.gateway.uploadLimitText)
        #expect(Set(GatewayUsageLimitName.allCases.map(\.rawValue)) == Set(document.gateway.usageLimits))
        for limit in GatewayUsageLimitName.allCases {
            #expect(GatewayUsageLimitName.find(limit.wireName) == limit)
        }
        #expect(GatewayConstants.requestHeaders == document.gateway.requestHeaders)
        #expect(GatewayConstants.phoneRoutes == document.gateway.phoneRoutes)

        #expect(RelayControlConstants.phoneCalls == document.control.phoneCalls)
        #expect(RelayControlConstants.deletedCloseCode == document.control.deletedCloseCode)
        #expect(RelayControlConstants.phoneSocketHeaders == document.control.phoneSocketHeaders)

        #expect(!document.updates.phoneCalls.isEmpty)
        #expect(!document.updates.feedFields.isEmpty)
        #expect(!document.updates.sandboxApkFields.isEmpty)
        #expect(document.updates.maxBuild > 0)
        #expect(document.updates.maxApkBytes > 0)

        #expect(Set(NarrowingKind.allCases.map(\.rawValue)) == Set(document.narrowing.kinds))
        for kind in NarrowingKind.allCases {
            #expect(NarrowingKind.find(kind.wireName) == kind)
        }
        #expect(NarrowingField.allCases.map(\.rawValue) == document.narrowing.fields)
        #expect(NarrowingResult.resultField == document.narrowing.resultField)
        #expect(Set(NarrowingResult.allCases.map(\.rawValue)) == Set(document.narrowing.results))
        for result in NarrowingResult.allCases {
            #expect(NarrowingResult.find(result.wireName) == result)
        }
    }
}
