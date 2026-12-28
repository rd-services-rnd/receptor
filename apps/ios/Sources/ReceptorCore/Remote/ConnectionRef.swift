import Foundation

public struct ConnectionRef: Hashable, Sendable, Codable {
    public let value: String

    private init(_ value: String) {
        self.value = value
    }

    public static func parse(_ raw: String?) throws -> ConnectionRef {
        guard let raw, isValidFormat(raw) else {
            throw RemoteValidationError.unreadableConnectionRef
        }
        return ConnectionRef(raw)
    }

    private static func isValidFormat(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        guard !bytes.isEmpty && bytes.count <= 32 else {
            return false
        }
        return bytes.allSatisfy { byte in
            (byte >= 0x30 && byte <= 0x39) || (byte >= 0x61 && byte <= 0x7a)
        }
    }
}
