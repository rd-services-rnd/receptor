import Foundation
import ReceptorProtocol

public struct SignedNarrowing: Sendable, Equatable {
    public let seq: Int64
    public let narrowing: RemoteNarrowing
    public let signature: Data

    public static let seqKey = NarrowingField.seq.wireName
    public static let kindKey = NarrowingField.kind.wireName
    public static let refKey = NarrowingField.ref.wireName
    public static let signatureKey = NarrowingField.signature.wireName
    public static let maxSeq: Int64 = 9_007_199_254_740_991

    private static let expectedKeys: Set<String> = [seqKey, kindKey, refKey, signatureKey]

    public init(seq: Int64, narrowing: RemoteNarrowing, signature: Data) {
        self.seq = seq
        self.narrowing = narrowing
        self.signature = signature
    }

    public static func findSeq(_ text: String) -> Int64? {
        let bytes = Array(text.utf8)
        guard !bytes.isEmpty && bytes.count <= 16 else {
            return nil
        }
        guard bytes[0] >= 0x31 && bytes[0] <= 0x39 else {
            return nil
        }
        guard bytes.dropFirst().allSatisfy({ $0 >= 0x30 && $0 <= 0x39 }) else {
            return nil
        }
        guard let parsed = Int64(text), parsed <= maxSeq else {
            return nil
        }
        return parsed
    }

    public static func parse(jsonData: Data) throws -> SignedNarrowing {
        let fields: [String: StrictJsonValue]
        do {
            fields = try StrictJson.parseObject(jsonData)
        } catch {
            throw RemoteValidationError.unreadableSignedNarrowing
        }
        guard Set(fields.keys) == expectedKeys else {
            throw RemoteValidationError.unreadableSignedNarrowing
        }
        guard case .number(let seqText) = fields[seqKey],
              let seq = findSeq(seqText) else {
            throw RemoteValidationError.unreadableSeq
        }
        guard case .string(let kind) = fields[kindKey],
              case .string(let ref) = fields[refKey],
              case .string(let signatureText) = fields[signatureKey] else {
            throw RemoteValidationError.unreadableSignedNarrowing
        }
        let narrowing = try RemoteNarrowing.parse(kind: kind, ref: ref)
        guard let signature = P256Primitives.findRawSignature(signatureText) else {
            throw RemoteValidationError.unreadableSignature
        }
        return SignedNarrowing(seq: seq, narrowing: narrowing, signature: signature)
    }

    public func toWireData() throws -> Data {
        let wire = WirePayload(
            seq: seq,
            kind: narrowing.kind.rawValue,
            ref: narrowing.toRefText(),
            signature: P256Primitives.encodeBase64Url(signature)
        )
        return try JSONEncoder().encode(wire)
    }

    private struct WirePayload: Codable {
        let seq: Int64
        let kind: String
        let ref: String
        let signature: String
    }
}
