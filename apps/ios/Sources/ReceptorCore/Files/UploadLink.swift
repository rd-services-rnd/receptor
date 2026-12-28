public protocol AgentLink: Sendable {
    var token: String { get }
    var connectionId: String { get }
    var expiresAtMs: Int64 { get }
}

extension AgentLink {
    public var id: String {
        String(token.prefix(FileLink.idLength))
    }
}

public struct UploadLink: AgentLink, Codable, Sendable, Equatable {
    public static let uploadKind = "upload"

    public let token: String
    public let connectionId: String
    public let folder: String
    public let maxBytes: Int64
    public let expiresAtMs: Int64

    public init(token: String, connectionId: String, folder: String, maxBytes: Int64, expiresAtMs: Int64) {
        self.token = token
        self.connectionId = connectionId
        self.folder = folder
        self.maxBytes = maxBytes
        self.expiresAtMs = expiresAtMs
    }

    public func buildUrl(_ address: FileLinkAddress) -> String {
        address.origin + FileLinkRoute.uploadPrefix + "/" + address.route.buildRouted(token)
    }
}
