import Foundation

public enum ViewOutcome: Equatable, Hashable, Sendable, Codable {
    case outsideRoots(path: String)
    case missing(path: String)
    case folder(path: String)
    case unreadable(path: String)
    case undecodable(path: String)
    case binary(path: String, sizeBytes: Int64)
    case inputRefused(message: String)
    case image(
        path: String,
        mimeType: String,
        width: Int,
        height: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        crop: [Int]? = nil
    )
    case text(first: Int, last: Int, more: Bool, cut: Bool)

    public var typeName: String {
        switch self {
        case .outsideRoots: "outside"
        case .missing: "missing"
        case .folder: "folder"
        case .unreadable: "unreadable"
        case .undecodable: "undecodable"
        case .binary: "binary"
        case .inputRefused: "input_refused"
        case .image: "image"
        case .text: "text"
        }
    }

    private enum CodingKeys: String, CodingKey {
        case type
        case path
        case sizeBytes
        case message
        case mimeType
        case width
        case height
        case sourceWidth
        case sourceHeight
        case crop
        case first
        case last
        case more
        case cut
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        let type = try container.decode(String.self, forKey: .type)
        switch type {
        case "outside":
            self = .outsideRoots(path: try container.decode(String.self, forKey: .path))
        case "missing":
            self = .missing(path: try container.decode(String.self, forKey: .path))
        case "folder":
            self = .folder(path: try container.decode(String.self, forKey: .path))
        case "unreadable":
            self = .unreadable(path: try container.decode(String.self, forKey: .path))
        case "undecodable":
            self = .undecodable(path: try container.decode(String.self, forKey: .path))
        case "binary":
            self = .binary(
                path: try container.decode(String.self, forKey: .path),
                sizeBytes: try container.decode(Int64.self, forKey: .sizeBytes)
            )
        case "input_refused":
            self = .inputRefused(message: try container.decode(String.self, forKey: .message))
        case "image":
            self = .image(
                path: try container.decode(String.self, forKey: .path),
                mimeType: try container.decode(String.self, forKey: .mimeType),
                width: try container.decode(Int.self, forKey: .width),
                height: try container.decode(Int.self, forKey: .height),
                sourceWidth: try container.decode(Int.self, forKey: .sourceWidth),
                sourceHeight: try container.decode(Int.self, forKey: .sourceHeight),
                crop: try container.decodeIfPresent([Int].self, forKey: .crop)
            )
        case "text":
            self = .text(
                first: try container.decode(Int.self, forKey: .first),
                last: try container.decode(Int.self, forKey: .last),
                more: try container.decode(Bool.self, forKey: .more),
                cut: try container.decode(Bool.self, forKey: .cut)
            )
        default:
            throw DecodingError.dataCorruptedError(
                forKey: .type,
                in: container,
                debugDescription: "Unknown view outcome type: \(type)"
            )
        }
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(typeName, forKey: .type)
        switch self {
        case .outsideRoots(let path),
                .missing(let path),
                .folder(let path),
                .unreadable(let path),
                .undecodable(let path):
            try container.encode(path, forKey: .path)
        case .binary(let path, let sizeBytes):
            try container.encode(path, forKey: .path)
            try container.encode(sizeBytes, forKey: .sizeBytes)
        case .inputRefused(let message):
            try container.encode(message, forKey: .message)
        case .image(let path, let mimeType, let width, let height, let sourceWidth, let sourceHeight, let crop):
            try container.encode(path, forKey: .path)
            try container.encode(mimeType, forKey: .mimeType)
            try container.encode(width, forKey: .width)
            try container.encode(height, forKey: .height)
            try container.encode(sourceWidth, forKey: .sourceWidth)
            try container.encode(sourceHeight, forKey: .sourceHeight)
            try container.encodeIfPresent(crop, forKey: .crop)
        case .text(let first, let last, let more, let cut):
            try container.encode(first, forKey: .first)
            try container.encode(last, forKey: .last)
            try container.encode(more, forKey: .more)
            try container.encode(cut, forKey: .cut)
        }
    }
}
