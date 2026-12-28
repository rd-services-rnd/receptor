import Foundation
import ReceptorCore
import Testing
@testable import Receptor

struct GatewayWebSocketErrorMappingTests {
    @Test(arguments: [
        (URLError.Code.cannotFindHost, GatewayWebSocketError.dnsFailure),
        (.dnsLookupFailed, .dnsFailure),
        (.secureConnectionFailed, .tlsFailure),
        (.serverCertificateUntrusted, .tlsFailure),
        (.serverCertificateHasBadDate, .tlsFailure),
        (.timedOut, .timeout),
        (.userAuthenticationRequired, .unauthorizedHandshake),
        (.notConnectedToInternet, .unreachable),
        (.networkConnectionLost, .unreachable),
        (.badServerResponse, .unreachable),
    ])
    func urlErrorCodesMap(code: URLError.Code, expected: GatewayWebSocketError) {
        #expect(GatewayWebSocketErrorMapping.toGatewayError(URLError(code), httpStatus: nil) == expected)
    }

    @Test func unauthorisedHandshakeStatusWinsOverTheTransportError() {
        let error = URLError(.badServerResponse)

        #expect(GatewayWebSocketErrorMapping.toGatewayError(error, httpStatus: 401) == .unauthorizedHandshake)
        #expect(GatewayWebSocketErrorMapping.toGatewayError(error, httpStatus: 500) == .unreachable)
    }

    @Test func nonUrlErrorsAreUnreachable() {
        #expect(GatewayWebSocketErrorMapping.toGatewayError(CancellationError(), httpStatus: nil) == .unreachable)
    }

    @Test func framesConvertBothWays() throws {
        let text = URLSessionGatewayWebSocketSession.toMessage(.text("hello"))
        let binary = URLSessionGatewayWebSocketSession.toMessage(.binary(Data([1, 2])))

        #expect(try URLSessionGatewayWebSocketSession.toEvent(text) == .frame(.text("hello")))
        #expect(try URLSessionGatewayWebSocketSession.toEvent(binary) == .frame(.binary(Data([1, 2]))))
    }
}
