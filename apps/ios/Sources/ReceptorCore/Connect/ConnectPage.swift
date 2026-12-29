public enum ConnectPage: Equatable, Sendable {
    case chooseApp
    case signIn
    case allowSharing
    case steps(app: ConnectApp, url: String)

    public static func decide(
        progress: HostedAddressProgress,
        app: ConnectApp?,
        startsWithSignIn: Bool,
        isSharingAllowed: Bool
    ) -> ConnectPage {
        switch progress {
        case .ready(let url, true, _):
            guard isSharingAllowed else {
                return .allowSharing
            }
            return app.map { .steps(app: $0, url: url) } ?? .chooseApp
        case .signedOut where app == nil && !startsWithSignIn:
            return .chooseApp
        case .signedOut, .confirming, .gettingAddress, .failed, .ready:
            return .signIn
        }
    }
}
