#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation

public enum OAuthCrypto {
    public static func sha256Hex(_ text: String) -> String {
        CompactJson.sha256Hex(text)
    }

    public static func sha256Base64Url(_ text: String) -> String {
        let asciiBytes = text.unicodeScalars.map { $0.value <= 0x7f ? UInt8($0.value) : 0x3f }
        let digest = SHA256.hash(data: Data(asciiBytes))
        return P256Primitives.encodeBase64Url(Data(digest))
    }

    public static func secretEquals(_ a: String, _ b: String) -> Bool {
        let lhs = Array(a.utf8)
        let rhs = Array(b.utf8)
        guard lhs.count == rhs.count else {
            return false
        }
        var diff: UInt8 = 0
        for index in lhs.indices {
            diff |= lhs[index] ^ rhs[index]
        }
        return diff == 0
    }
}
