#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation
@testable import ReceptorCore

enum P256TestSigner {
    static func signEnrol(
        _ key: P256.Signing.PrivateKey,
        challenge: String,
        grant: GatewayGrant,
        account: GatewayAccount
    ) throws -> Data {
        try signRaw(key, statement: EnrolStatement.build(challenge: challenge, grant: grant, account: account))
    }

    static func signRaw(_ key: P256.Signing.PrivateKey, statement: Data) throws -> Data {
        let raw = try key.signature(for: statement).rawRepresentation
        let r = Array(raw.prefix(P256Primitives.coordinateBytes))
        let s = Array(raw.suffix(P256Primitives.coordinateBytes))
        let lowS = isAbove(s, P256Primitives.halfOrderBytes) ? subtractFromOrder(s) : s
        return Data(r + lowS)
    }

    static func toHighS(_ raw: Data) -> Data {
        let r = Array(raw.prefix(P256Primitives.coordinateBytes))
        let s = Array(raw.suffix(P256Primitives.coordinateBytes))
        return Data(r + subtractFromOrder(s))
    }

    private static func subtractFromOrder(_ value: [UInt8]) -> [UInt8] {
        var result = [UInt8](repeating: 0, count: value.count)
        var borrow = 0
        for index in stride(from: value.count - 1, through: 0, by: -1) {
            var digit = Int(P256Primitives.orderBytes[index]) - Int(value[index]) - borrow
            borrow = digit < 0 ? 1 : 0
            if digit < 0 {
                digit += 256
            }
            result[index] = UInt8(digit)
        }
        return result
    }

    private static func isAbove(_ lhs: [UInt8], _ rhs: [UInt8]) -> Bool {
        for index in 0..<lhs.count where lhs[index] != rhs[index] {
            return lhs[index] > rhs[index]
        }
        return false
    }
}
