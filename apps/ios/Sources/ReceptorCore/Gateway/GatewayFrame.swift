import Foundation

public enum GatewayFrame: Equatable, Sendable {
    case text(String)
    case binary(Data)
}

public enum GatewayFrameError: Error, Equatable, Sendable {
    case invalidRequestId
    case binaryChunkTooLarge
}
