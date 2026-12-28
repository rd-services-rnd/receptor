import Foundation
import ReceptorCore

struct URLSessionGatewayHttp: GatewayHttpPort {
    private let session: URLSession

    init(session: URLSession = .shared) {
        self.session = session
    }

    func send(
        method: String,
        url: String,
        headers: [(String, String)],
        body: String?
    ) async throws -> GatewayHttpResponse {
        var request = URLRequest(url: try GatewayUrl.parse(url))
        request.httpMethod = method
        for (name, value) in headers {
            request.addValue(value, forHTTPHeaderField: name)
        }
        request.httpBody = body.map { Data($0.utf8) }
        let (data, response) = try await session.data(for: request)
        guard let http = response as? HTTPURLResponse else {
            throw GatewayTransportError.notHttpResponse
        }
        return GatewayHttpResponse(status: http.statusCode, body: String(decoding: data, as: UTF8.self))
    }
}
