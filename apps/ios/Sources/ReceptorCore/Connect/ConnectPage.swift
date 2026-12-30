public enum ConnectPage: Equatable, Sendable {
    case chooseApp
    case signIn
    case allowSharing
    case offerNotices(app: ConnectApp)
    case steps(app: ConnectApp, url: String)

    public static func decide(
        progress: HostedAddressProgress,
        app: ConnectApp?,
        startsWithSignIn: Bool,
        isSharingAllowed: Bool,
        areNoticesUndecided: Bool
    ) -> ConnectPage {
        switch progress {
        case .ready(let url, true, _):
            guard isSharingAllowed else {
                return .allowSharing
            }
            guard let app else {
                return .chooseApp
            }
            return areNoticesUndecided ? .offerNotices(app: app) : .steps(app: app, url: url)
        case .signedOut where app == nil && !startsWithSignIn:
            return .chooseApp
        case .signedOut, .confirming, .gettingAddress, .failed, .ready:
            return .signIn
        }
    }
}
