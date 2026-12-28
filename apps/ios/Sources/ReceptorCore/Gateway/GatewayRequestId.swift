import Foundation
import ReceptorProtocol

public enum GatewayRequestId {
    public static let byteCount = GatewayBinaryFrameHeader.idBytes
    public static let hexCharsPerByte = 2
    public static let hexLength = byteCount * hexCharsPerByte

    public static func isWellFormed(_ text: String) -> Bool {
        let bytes = Array(text.utf8)
        guard bytes.count == hexLength else {
            return false
        }
        return bytes.allSatisfy(isLowercaseHexByte)
    }

    static func isLowercaseHexByte(_ byte: UInt8) -> Bool {
        (byte >= 0x30 && byte <= 0x39) || (byte >= 0x61 && byte <= 0x66)
    }
}
