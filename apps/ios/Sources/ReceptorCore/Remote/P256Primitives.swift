#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation

public enum P256Primitives {
    public static let coordinateBytes = 32
    public static let rawSignatureBytes = 2 * coordinateBytes
    public static let spkiBytes = 91

    public static let spkiPrefixBytes: [UInt8] = [
        0x30, 0x59, 0x30, 0x13, 0x06, 0x07, 0x2a, 0x86,
        0x48, 0xce, 0x3d, 0x02, 0x01, 0x06, 0x08, 0x2a,
        0x86, 0x48, 0xce, 0x3d, 0x03, 0x01, 0x07, 0x03,
        0x42, 0x00, 0x04,
    ]

    public static let orderBytes: [UInt8] = [
        0xff, 0xff, 0xff, 0xff, 0x00, 0x00, 0x00, 0x00,
        0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
        0xbc, 0xe6, 0xfa, 0xad, 0xa7, 0x17, 0x9e, 0x84,
        0xf3, 0xb9, 0xca, 0xc2, 0xfc, 0x63, 0x25, 0x51,
    ]

    public static let halfOrderBytes: [UInt8] = [
        0x7f, 0xff, 0xff, 0xff, 0x80, 0x00, 0x00, 0x00,
        0x7f, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff,
        0xde, 0x73, 0x7d, 0x56, 0xd3, 0x8b, 0xcf, 0x42,
        0x79, 0xdc, 0xe5, 0x61, 0x7e, 0x31, 0x92, 0xa8,
    ]

    public static func findRawSignature(_ base64Url: String?) -> Data? {
        guard let base64Url, isRawSignatureBase64UrlShape(base64Url) else {
            return nil
        }
        let standard = base64Url
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/") + "=="
        guard let decoded = Data(base64Encoded: standard), decoded.count == rawSignatureBytes else {
            return nil
        }
        return decoded
    }

    public static func encodeBase64Url(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    public static func findSpkiPublicKey(_ spkiBase64: String) -> P256.Signing.PublicKey? {
        guard isSpkiBase64Shape(spkiBase64),
              let spki = Data(base64Encoded: spkiBase64),
              spki.count == spkiBytes,
              spki.prefix(spkiPrefixBytes.count).elementsEqual(spkiPrefixBytes) else {
            return nil
        }
        let x963 = spki.dropFirst(spkiPrefixBytes.count - 1)
        return try? P256.Signing.PublicKey(x963Representation: x963)
    }

    public static func isLowSRawSignature(_ raw: Data) -> Bool {
        guard raw.count == rawSignatureBytes else {
            return false
        }
        let r = Array(raw.prefix(coordinateBytes))
        let s = Array(raw.suffix(coordinateBytes))
        guard !isZero(r), compareUnsigned(r, orderBytes) < 0 else {
            return false
        }
        guard !isZero(s), compareUnsigned(s, halfOrderBytes) <= 0 else {
            return false
        }
        return true
    }

    public static func isValidSignature(
        _ rawSignature: Data,
        for statement: Data,
        publicKey: P256.Signing.PublicKey
    ) -> Bool {
        guard isLowSRawSignature(rawSignature) else {
            return false
        }
        guard let signature = try? P256.Signing.ECDSASignature(rawRepresentation: rawSignature) else {
            return false
        }
        return publicKey.isValidSignature(signature, for: statement)
    }

    private static func isSpkiBase64Shape(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        guard bytes.count == 124 else {
            return false
        }
        guard bytes[122] == 0x3d && bytes[123] == 0x3d else {
            return false
        }
        guard isBase64QuadPaddingChar(bytes[121]) else {
            return false
        }
        return bytes[0..<121].allSatisfy(isBase64Char)
    }

    private static func isRawSignatureBase64UrlShape(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        guard bytes.count == 86 else {
            return false
        }
        guard isBase64QuadPaddingChar(bytes[85]) else {
            return false
        }
        return bytes[0..<85].allSatisfy(isBase64UrlChar)
    }

    private static func isBase64Char(_ byte: UInt8) -> Bool {
        isAlphaNumeric(byte) || byte == 0x2b || byte == 0x2f
    }

    private static func isBase64UrlChar(_ byte: UInt8) -> Bool {
        isAlphaNumeric(byte) || byte == 0x2d || byte == 0x5f
    }

    private static func isBase64QuadPaddingChar(_ byte: UInt8) -> Bool {
        byte == 0x41 || byte == 0x51 || byte == 0x67 || byte == 0x77
    }

    private static func isAlphaNumeric(_ byte: UInt8) -> Bool {
        (byte >= 0x41 && byte <= 0x5a)
            || (byte >= 0x61 && byte <= 0x7a)
            || (byte >= 0x30 && byte <= 0x39)
    }

    private static func isZero(_ bytes: [UInt8]) -> Bool {
        bytes.allSatisfy { $0 == 0 }
    }

    private static func compareUnsigned(_ lhs: [UInt8], _ rhs: [UInt8]) -> Int {
        for index in 0..<lhs.count {
            if lhs[index] < rhs[index] {
                return -1
            }
            if lhs[index] > rhs[index] {
                return 1
            }
        }
        return 0
    }
}
