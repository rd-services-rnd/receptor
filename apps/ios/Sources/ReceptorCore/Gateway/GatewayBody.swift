import Foundation

public enum GatewayBody: Equatable, Hashable, Sendable {
    case text(String)
    case binary(Data)

    public var sizeBytes: Int64 {
        switch self {
        case .text(let value):
            Self.countUtf8Bytes(value)
        case .binary(let data):
            Int64(data.count)
        }
    }

    public func toText() -> String {
        switch self {
        case .text(let value):
            value
        case .binary(let data):
            String(decoding: data, as: UTF8.self)
        }
    }

    public func toData() -> Data {
        switch self {
        case .text(let value):
            Data(value.utf8)
        case .binary(let data):
            data
        }
    }

    public static func countUtf8Bytes(_ text: String) -> Int64 {
        Int64(text.utf8.count)
    }
}
