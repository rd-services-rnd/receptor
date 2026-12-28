import Foundation

public struct GatewayRoute: Hashable, Sendable, Codable {
    private static let phoneIdLength = 12
    private static let separatorByte: UInt8 = 0x2e
    private static let expectedByteCount = phoneIdLength + 1 + GatewayRequestId.hexLength + 1

    public let prefix: String

    private init(_ prefix: String) {
        self.prefix = prefix
    }

    public func buildRouted(_ value: String) -> String {
        prefix + value
    }

    public static func find(_ text: String) -> GatewayRoute? {
        let bytes = Array(text.utf8)
        guard bytes.count == expectedByteCount else {
            return nil
        }
        guard bytes[phoneIdLength] == separatorByte,
              bytes[expectedByteCount - 1] == separatorByte else {
            return nil
        }
        let phoneSlice = String(decoding: bytes[0..<phoneIdLength], as: UTF8.self)
        guard (try? RelayPhoneId.parse(phoneSlice)) != nil else {
            return nil
        }
        let tagSlice = bytes[(phoneIdLength + 1)..<(expectedByteCount - 1)]
        guard tagSlice.allSatisfy(GatewayRequestId.isLowercaseHexByte) else {
            return nil
        }
        return GatewayRoute(text)
    }
}
