import Foundation
import ReceptorProtocol

public struct GatewayBinaryFrame: Equatable, Sendable {
    public static let headerBytes = GatewayBinaryFrameHeader.totalBytes
    private static let hexDigits: [UInt8] = Array("0123456789abcdef".utf8)

    public let kind: GatewayBinaryFrameKind
    public let id: String
    public let payload: Data

    public init(kind: GatewayBinaryFrameKind, id: String, payload: Data) {
        self.kind = kind
        self.id = id
        self.payload = payload
    }

    public static func build(kind: GatewayBinaryFrameKind, id: String, payload: Data) throws -> Data {
        guard GatewayRequestId.isWellFormed(id) else {
            throw GatewayFrameError.invalidRequestId
        }
        var frame = Data()
        frame.reserveCapacity(headerBytes + payload.count)
        frame.append(kind.codeByte)
        let idBytes = Array(id.utf8)
        for index in 0..<GatewayRequestId.byteCount {
            let hi = hexNibble(idBytes[index * GatewayRequestId.hexCharsPerByte])
            let lo = hexNibble(idBytes[index * GatewayRequestId.hexCharsPerByte + 1])
            frame.append((hi << 4) | lo)
        }
        frame.append(payload)
        return frame
    }

    public static func find(_ bytes: Data) -> GatewayBinaryFrame? {
        guard bytes.count >= headerBytes else {
            return nil
        }
        let start = bytes.startIndex
        guard let kind = GatewayBinaryFrameKind.find(code: Int(bytes[start])) else {
            return nil
        }
        var hex: [UInt8] = []
        hex.reserveCapacity(GatewayRequestId.hexLength)
        for offset in 1...GatewayRequestId.byteCount {
            let byte = bytes[bytes.index(start, offsetBy: offset)]
            hex.append(hexDigits[Int(byte >> 4)])
            hex.append(hexDigits[Int(byte & 0x0f)])
        }
        let id = String(decoding: hex, as: UTF8.self)
        let payloadStart = bytes.index(start, offsetBy: headerBytes)
        return GatewayBinaryFrame(kind: kind, id: id, payload: Data(bytes[payloadStart...]))
    }

    private static func hexNibble(_ byte: UInt8) -> UInt8 {
        if byte >= 0x30 && byte <= 0x39 {
            return byte - 0x30
        }
        return byte - 0x61 + 10
    }
}
