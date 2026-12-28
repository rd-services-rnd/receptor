#if canImport(CryptoKit)
import CryptoKit
#else
import Crypto
#endif
import Foundation

enum CompactJson {
    private static let hexDigits: [UInt8] = Array("0123456789abcdef".utf8)

    static func encodeStringArray(_ items: [String]) -> String {
        var result = "["
        for (index, item) in items.enumerated() {
            if index > 0 {
                result.append(",")
            }
            appendQuoted(item, to: &result)
        }
        result.append("]")
        return result
    }

    static func sha256Hex(_ text: String) -> String {
        let digest = SHA256.hash(data: Data(text.utf8))
        var bytes: [UInt8] = []
        bytes.reserveCapacity(64)
        for byte in digest {
            bytes.append(hexDigits[Int(byte >> 4)])
            bytes.append(hexDigits[Int(byte & 0x0f)])
        }
        return String(decoding: bytes, as: UTF8.self)
    }

    private static func appendQuoted(_ value: String, to output: inout String) {
        output.append("\"")
        for scalar in value.unicodeScalars {
            switch scalar.value {
            case 0x08:
                output.append("\\b")
            case 0x09:
                output.append("\\t")
            case 0x0a:
                output.append("\\n")
            case 0x0c:
                output.append("\\f")
            case 0x0d:
                output.append("\\r")
            case 0x22:
                output.append("\\\"")
            case 0x5c:
                output.append("\\\\")
            case 0x00...0x1f:
                let hi = Character(Unicode.Scalar(hexDigits[Int(scalar.value >> 4)]))
                let lo = Character(Unicode.Scalar(hexDigits[Int(scalar.value & 0x0f)]))
                output.append("\\u00")
                output.append(hi)
                output.append(lo)
            default:
                output.unicodeScalars.append(scalar)
            }
        }
        output.append("\"")
    }
}
