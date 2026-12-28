#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation

public enum RelayNarrowKey: Sendable, Equatable {
    case builtIn(P256.Signing.PublicKey)
    case notBuiltIn
    case unreadable
    case noVerifier

    public static let shippedKeyBase64 = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEOr41WxnbrKzzM880MSKDSh3PO8/2EDZGXj580sE1YyqcOTY6eDwTXApwY0Pfw+r0Ie4a0XoNSGqCUVQcuyg1ag=="

    public static var shipped: RelayNarrowKey {
        parse(shippedKeyBase64)
    }

    public static func == (lhs: RelayNarrowKey, rhs: RelayNarrowKey) -> Bool {
        switch (lhs, rhs) {
        case (.builtIn(let left), .builtIn(let right)):
            return left.x963Representation == right.x963Representation
        case (.notBuiltIn, .notBuiltIn),
             (.unreadable, .unreadable),
             (.noVerifier, .noVerifier):
            return true
        default:
            return false
        }
    }

    public static func parse(_ builtIn: String) -> RelayNarrowKey {
        if builtIn.isEmpty {
            return .notBuiltIn
        }
        guard let key = P256Primitives.findSpkiPublicKey(builtIn) else {
            return .unreadable
        }
        return .builtIn(key)
    }

    public func isSignedBy(statement: Data, signature: Data) -> Bool {
        guard case .builtIn(let key) = self else {
            return false
        }
        return P256Primitives.isValidSignature(signature, for: statement, publicKey: key)
    }
}
