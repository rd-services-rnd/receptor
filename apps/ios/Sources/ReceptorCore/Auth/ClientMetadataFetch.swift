import Foundation

public struct ClientMetadataDownload: Equatable, Sendable {
    public let status: Int
    public let body: Data

    public init(status: Int, body: Data) {
        self.status = status
        self.body = body
    }
}

public struct ClientMetadataFetch: Sendable {
    public typealias Resolve = @Sendable (_ host: String) async -> [[UInt8]]?
    public typealias Download = @Sendable (_ url: URL, _ maxBytes: Int64) async -> ClientMetadataDownload?

    public static let maxBytes = GatewayBodyLimit.clientMetadata.maxBytes
    static let okStatus = 200
    static let httpsScheme = "https"

    private let resolve: Resolve
    private let download: Download
    private let recordFailure: FailureRecorder

    public init(resolve: @escaping Resolve, download: @escaping Download, recordFailure: @escaping FailureRecorder) {
        self.resolve = resolve
        self.download = download
        self.recordFailure = recordFailure
    }

    public func fetch(_ address: String) async -> [String: JsonValue]? {
        guard let parts = URLComponents(string: address),
              parts.scheme == Self.httpsScheme,
              let host = parts.host, !host.isEmpty,
              let target = parts.url else {
            recordFailure("OAuth client metadata address invalid")
            return nil
        }
        guard let addresses = await resolve(host) else {
            recordFailure("OAuth client metadata lookup failed")
            return nil
        }
        guard !addresses.isEmpty, addresses.allSatisfy(PublicIpAddress.isPublic) else {
            recordFailure("OAuth client metadata host not public")
            return nil
        }
        guard let reply = await download(target, Self.maxBytes),
              reply.status == Self.okStatus,
              reply.body.count <= Self.maxBytes else {
            recordFailure("OAuth client metadata fetch failed")
            return nil
        }
        switch ClientMetadataBody.parse(String(decoding: reply.body, as: UTF8.self), recordInputFailure: recordFailure) {
        case .document(let metadata):
            return metadata
        case .invalid:
            return nil
        }
    }
}
