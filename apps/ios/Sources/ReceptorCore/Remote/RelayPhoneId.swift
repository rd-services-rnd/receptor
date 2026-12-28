import Foundation

public struct RelayPhoneId: Hashable, Sendable, Codable {
    public let value: String

    private init(_ value: String) {
        self.value = value
    }

    public static func parse(_ raw: String?) throws -> RelayPhoneId {
        guard let raw, isValidFormat(raw) else {
            throw RemoteValidationError.unreadablePhoneId
        }
        return RelayPhoneId(raw)
    }

    private static func isValidFormat(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        guard bytes.count == 12 else {
            return false
        }
        return bytes.allSatisfy { byte in
            (byte >= 0x30 && byte <= 0x39) || (byte >= 0x61 && byte <= 0x66)
        }
    }
}
