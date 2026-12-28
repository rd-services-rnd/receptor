import Foundation
import ReceptorCore

enum GatewayWebSocketErrorMapping {
    private static let dnsCodes: Set<URLError.Code> = [.cannotFindHost, .dnsLookupFailed]
    private static let tlsCodes: Set<URLError.Code> = [
        .secureConnectionFailed,
        .serverCertificateHasBadDate,
        .serverCertificateUntrusted,
        .serverCertificateHasUnknownRoot,
        .serverCertificateNotYetValid,
        .clientCertificateRejected,
        .clientCertificateRequired,
        .appTransportSecurityRequiresSecureConnection,
    ]

    static func toGatewayError(_ error: any Error, httpStatus: Int?) -> GatewayWebSocketError {
        if httpStatus == HttpNames.Status.unauthorized {
            return .unauthorizedHandshake
        }
        guard let urlError = error as? URLError else {
            return .unreachable
        }
        return toGatewayError(urlError.code)
    }

    static func toGatewayError(_ code: URLError.Code) -> GatewayWebSocketError {
        if code == .userAuthenticationRequired {
            return .unauthorizedHandshake
        }
        if code == .timedOut {
            return .timeout
        }
        if dnsCodes.contains(code) {
            return .dnsFailure
        }
        if tlsCodes.contains(code) {
            return .tlsFailure
        }
        return .unreachable
    }
}
