import Foundation
import ReceptorCore

struct LocalHttpResponder: Sendable {
    let router: PhoneHttpRouter
    let hostCheck: LocalHostCheck

    func respond(_ message: LocalHttpMessage, peerAddress: String) async -> PhoneHttpResponse {
        let admission = hostCheck.admit(
            peerAddress: peerAddress,
            host: message.headers[LocalHttpConnection.hostHeader],
            origin: message.headers[LocalHttpConnection.originHeader]
        )
        switch admission {
        case .unknownHost:
            return .text(status: LocalHttpConnection.unknownHostStatus, body: LocalHttpConnection.unknownHostText)
        case .originRefused:
            return Self.buildOriginRefused()
        case .admitted(let base):
            do {
                let request = try PhoneHttpRequest.parse(
                    method: message.method,
                    target: message.target,
                    headers: message.headers,
                    body: message.body,
                    source: .ofPeer(peerAddress)
                )
                return await router.handle(request, base: base)
            } catch {
                AppLog.record(.localRequestUnreadable)
                return .text(status: LocalHttpParser.badRequestStatus, body: LocalHttpParser.badRequestText)
            }
        }
    }

    static func buildOriginRefused() -> PhoneHttpResponse {
        let reply = McpServer.errorReply(
            status: LocalHttpConnection.originRefusedStatus,
            id: nil,
            code: McpProtocol.invalidRequest,
            message: LocalHttpConnection.originRefusedMessage
        )
        do {
            return try .json(status: reply.status, body: reply.body ?? [:])
        } catch {
            AppLog.record(.localResponseUnsent)
            return .text(status: reply.status, body: LocalHttpConnection.originRefusedMessage)
        }
    }
}
