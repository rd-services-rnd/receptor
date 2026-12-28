import Foundation
import ReceptorCore

final class URLSessionClientMetadataDownload: NSObject, URLSessionTaskDelegate, Sendable {
    static let readTimeoutSeconds: TimeInterval = 5
    static let totalTimeoutSeconds: TimeInterval = 10
    static let acceptHeader = "Accept"
    static let jsonType = "application/json"

    private let session: URLSession

    override init() {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.urlCache = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        configuration.timeoutIntervalForRequest = Self.readTimeoutSeconds
        configuration.timeoutIntervalForResource = Self.totalTimeoutSeconds
        session = URLSession(configuration: configuration)
        super.init()
    }

    func download(_ url: URL, maxBytes: Int64) async -> ClientMetadataDownload? {
        var request = URLRequest(url: url)
        request.setValue(Self.jsonType, forHTTPHeaderField: Self.acceptHeader)
        do {
            let (bytes, response) = try await session.bytes(for: request, delegate: self)
            guard let http = response as? HTTPURLResponse else {
                bytes.task.cancel()
                return nil
            }
            var body = Data()
            for try await byte in bytes {
                body.append(byte)
                if body.count > maxBytes {
                    bytes.task.cancel()
                    break
                }
            }
            return ClientMetadataDownload(status: http.statusCode, body: body)
        } catch {
            AppLog.record(.clientMetadataDownloadFailed, code: (error as NSError).code)
            return nil
        }
    }

    func urlSession(
        _ session: URLSession,
        task: URLSessionTask,
        willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest
    ) async -> URLRequest? {
        nil
    }
}
