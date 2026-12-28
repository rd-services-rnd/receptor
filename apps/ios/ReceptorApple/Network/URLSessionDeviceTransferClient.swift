import Foundation
import ReceptorCore

final class URLSessionDeviceTransferClient: NSObject, DeviceTransferClient, URLSessionTaskDelegate, Sendable {
    static let timeoutSeconds: TimeInterval = 60
    static let okStatus = 200
    static let identityEncoding = "identity"
    static let acceptEncodingHeader = "Accept-Encoding"
    static let bindMethod = "POST"
    static let contentTypeHeader = "Content-Type"
    static let formContentType = "application/x-www-form-urlencoded"
    static let deviceField = "device"
    static let urlField = "url"

    private let session: URLSession

    override init() {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.urlCache = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        session = URLSession(configuration: configuration)
        super.init()
    }

    func bind(
        origin: String,
        url: String,
        device: DeviceSet.Handle,
        proof: DeviceTransfer.Proof
    ) async throws -> DeviceTransfer.Link {
        var request = try buildRequest(origin + DeviceTransfer.path, proof: proof)
        request.httpMethod = Self.bindMethod
        request.setValue(Self.formContentType, forHTTPHeaderField: Self.contentTypeHeader)
        request.httpBody = Data("\(Self.deviceField)=\(device.value)&\(Self.urlField)=\(PathSegment.encode(url))".utf8)
        let (reply, response) = try await session.data(for: request, delegate: self)
        guard (response as? HTTPURLResponse)?.statusCode == Self.okStatus else {
            throw DeviceTransferClientError.unavailable
        }
        guard let link = DeviceTransfer.Link.find(origin: origin, url: String(decoding: reply, as: UTF8.self)) else {
            throw DeviceTransferClientError.invalidReply
        }
        return link
    }

    func fetch<Saved: Sendable>(
        _ link: DeviceTransfer.Link,
        proof: DeviceTransfer.Proof,
        save: @Sendable (DeviceTransfer.FileInfo, URL) async throws -> Saved
    ) async throws -> Saved {
        let request = try buildRequest(link.url, proof: proof)
        let (file, response) = try await session.download(for: request, delegate: self)
        defer { removeLeftover(file) }
        guard let http = response as? HTTPURLResponse, http.statusCode == Self.okStatus else {
            throw DeviceTransferClientError.unavailable
        }
        guard let info = DeviceTransfer.FileInfo.find(
            source: http.value(forHTTPHeaderField: DeviceTransfer.sourceHeader) ?? "",
            encoded: http.value(forHTTPHeaderField: DeviceTransfer.filenameHeader) ?? ""
        ) else {
            throw DeviceTransferClientError.invalidReply
        }
        return try await save(info, file)
    }

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest
    ) async -> URLRequest? {
        nil
    }

    private func buildRequest(_ url: String, proof: DeviceTransfer.Proof) throws -> URLRequest {
        var request = URLRequest(url: try GatewayUrl.parse(url), timeoutInterval: Self.timeoutSeconds)
        request.setValue(proof.value, forHTTPHeaderField: DeviceTransfer.proofHeader)
        request.setValue(Self.identityEncoding, forHTTPHeaderField: Self.acceptEncodingHeader)
        return request
    }

    private func removeLeftover(_ file: URL) {
        guard FileManager.default.fileExists(atPath: file.path(percentEncoded: false)) else {
            return
        }
        do {
            try FileManager.default.removeItem(at: file)
        } catch {
            AppLog.record(.deviceDownloadNotRemoved)
        }
    }
}

enum DeviceTransferClientError: Error, Equatable, Sendable {
    case unavailable
    case invalidReply
}
