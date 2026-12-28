import Foundation
import ReceptorProtocol

public enum GatewayReply {
    public static let maxChunkUtf16Units = 256 * 1024
    public static let maxBinaryChunkBytes = 256 * 1024
    public static let replyWindowBytes = Int64(GatewayConstants.replyWindowBytes)
    public static let endFailedField = GatewayConstants.endFailedField

    public static func buildConnectionEnded(_ ref: ConnectionRef) -> String {
        encodeObject([
            GatewayConstants.frameField: .string(GatewayFrameType.connectionEnded.wireName),
            NarrowingField.ref.wireName: .string(ref.value)
        ])
    }

    public static func buildFrames(
        id: String,
        status: Int,
        headers: [String: String],
        body: String
    ) -> [String] {
        var frames = [buildHead(id: id, status: status, headers: headers)]
        for chunk in splitIntoChunks(body) {
            frames.append(buildChunk(id: id, data: chunk))
        }
        frames.append(buildEnd(id: id))
        return frames
    }

    public static func buildHead(
        id: String,
        status: Int,
        headers: [String: String]
    ) -> String {
        encodeObject([
            GatewayConstants.frameField: .string(GatewayFrameType.head.wireName),
            "id": .string(id),
            "status": .int(Int64(status)),
            "headers": .object(headers.mapValues { .string($0) }),
        ])
    }

    public static func buildChunk(id: String, data: String) -> String {
        encodeObject([
            GatewayConstants.frameField: .string(GatewayFrameType.chunk.wireName),
            "id": .string(id),
            "data": .string(data),
        ])
    }

    public static func buildEnd(id: String, isFailed: Bool = false, readUntrusted: Bool? = nil) -> String {
        var fields: [String: JsonValue] = [
            GatewayConstants.frameField: .string(GatewayFrameType.end.wireName),
            "id": .string(id),
        ]
        if isFailed {
            fields[endFailedField] = .bool(true)
        } else if let readUntrusted {
            fields[DeviceSet.readUntrustedField] = .bool(readUntrusted)
        }
        return encodeObject(fields)
    }

    public static func buildBinaryChunk(id: String, bytes: Data) throws -> Data {
        guard bytes.count <= maxBinaryChunkBytes else {
            throw GatewayFrameError.binaryChunkTooLarge
        }
        return try GatewayBinaryFrame.build(kind: .replyBody, id: id, payload: bytes)
    }

    public static func splitIntoChunks(
        _ text: String,
        maxCodeUnits: Int = maxChunkUtf16Units
    ) -> [String] {
        guard !text.isEmpty, maxCodeUnits > 0 else {
            return []
        }
        var chunks: [String] = []
        var current = ""
        var currentUnits = 0
        for scalar in text.unicodeScalars {
            let scalarUnits = scalar.utf16.count
            if !current.isEmpty && currentUnits + scalarUnits > maxCodeUnits {
                chunks.append(current)
                current = ""
                currentUnits = 0
            }
            current.unicodeScalars.append(scalar)
            currentUnits += scalarUnits
        }
        if !current.isEmpty {
            chunks.append(current)
        }
        return chunks
    }

    private static func encodeObject(_ fields: [String: JsonValue]) -> String {
        let data = (try? JsonValue.object(fields).toJsonData()) ?? Data()
        return String(decoding: data, as: UTF8.self)
    }
}
