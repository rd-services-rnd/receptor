import Foundation

public enum HostedAddressProgress: Equatable, Sendable {
    case signedOut(refusal: SignInRefusal?)
    case confirming(GatewaySignIn.Confirming)
    case gettingAddress
    case failed(message: String)
    case ready(url: String, isLinked: Bool, problem: String?)

    public static func decide(
        signIn: GatewaySignIn,
        signInRefusal: SignInRefusal?,
        isEnrolled: Bool,
        gatewayBase: String,
        linkState: HostedLinkState,
        nowMs: Int64
    ) -> HostedAddressProgress {
        if isEnrolled {
            return buildReady(url: PhoneHttpRouter.buildResource(base: gatewayBase), linkState: linkState)
        }
        switch signIn {
        case .confirming(let confirming) where confirming.isCurrent(at: nowMs):
            return .confirming(confirming)
        case .granted:
            guard case .failed(let message, let isSignInRefused) = linkState else { return .gettingAddress }
            return isSignInRefused ? .signedOut(refusal: .tookTooLong) : .failed(message: message)
        case .confirming:
            return .signedOut(refusal: signInRefusal ?? .tookTooLong)
        case .none, .started:
            return .signedOut(refusal: signInRefusal)
        }
    }

    public var readyUrl: String? {
        guard case .ready(let url, _, _) = self else {
            return nil
        }
        return url
    }

    private static func buildReady(url: String, linkState: HostedLinkState) -> HostedAddressProgress {
        switch linkState {
        case .asleep(_, let isLinked):
            return .ready(url: url, isLinked: isLinked, problem: nil)
        case .failed(let message, _):
            return .ready(url: url, isLinked: true, problem: message)
        case .off, .connecting, .givenUp:
            return .ready(url: url, isLinked: true, problem: nil)
        }
    }
}
