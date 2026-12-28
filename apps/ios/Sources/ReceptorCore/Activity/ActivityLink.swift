public enum FileLinkEndCause: String, Codable, Sendable, Equatable {
    case used = "used"
    case owner = "owner"
    case agent = "agent"
    case access = "access"
}

public struct FileLinkEnd: Codable, Sendable, Equatable {
    public let cause: FileLinkEndCause
    public let atMs: Int64

    public init(cause: FileLinkEndCause, atMs: Int64) {
        self.cause = cause
        self.atMs = atMs
    }
}

public struct ActivityLink: Codable, Sendable, Equatable {
    public enum Direction: String, Codable, Sendable, Equatable {
        case download = "download"
        case upload = "upload"
    }

    public let id: String
    public let connectionId: String
    public let direction: Direction
    public let expiresAtMs: Int64
    public let isOnce: Bool
    public let device: String?
    public let end: FileLinkEnd?

    static func build(_ link: FileLink, device: DeviceSet.Handle?) -> ActivityLink {
        ActivityLink(
            id: link.id,
            connectionId: link.connectionId,
            direction: .download,
            expiresAtMs: link.expiresAtMs,
            isOnce: link.isOnce,
            device: device?.value,
            end: nil
        )
    }

    public static func build(_ link: UploadLink) -> ActivityLink {
        ActivityLink(
            id: link.id,
            connectionId: link.connectionId,
            direction: .upload,
            expiresAtMs: link.expiresAtMs,
            isOnce: true,
            device: nil,
            end: nil
        )
    }

    func ending(_ end: FileLinkEnd) -> ActivityLink {
        ActivityLink(
            id: id,
            connectionId: connectionId,
            direction: direction,
            expiresAtMs: expiresAtMs,
            isOnce: isOnce,
            device: device,
            end: self.end ?? end
        )
    }

    func isSame(as other: ActivityLink) -> Bool {
        id == other.id && connectionId == other.connectionId
    }
}

public enum ActivityLinkState: Sendable, Equatable {
    case working
    case expired
    case ended(FileLinkEnd?)

    public static func find(_ link: ActivityLink, isLive: Bool, nowMs: Int64) -> ActivityLinkState {
        if let end = link.end {
            return .ended(end)
        }
        guard nowMs < link.expiresAtMs else {
            return .expired
        }
        return isLive ? .working : .ended(nil)
    }
}
