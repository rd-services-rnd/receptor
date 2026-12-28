import Foundation

public enum HostedFailureText {
    public static let dns = "Can't find Receptor's servers on this network"
    public static let tls = "Couldn't make a secure connection to Receptor's servers"
    public static let timeout = "Receptor's servers didn't answer in time"
    public static let unreachable = "Can't reach Receptor's servers on this network"

    public static func describe(_ error: any Error) -> String {
        if let webSocketError = error as? GatewayWebSocketError {
            switch webSocketError {
            case .dnsFailure:
                return dns
            case .tlsFailure:
                return tls
            case .timeout:
                return timeout
            case .unauthorizedHandshake, .unreachable:
                return unreachable
            }
        }
        if let enrolmentError = error as? HostedEnrolmentError {
            return enrolmentError.ownerText
        }
        return unreachable
    }
}
