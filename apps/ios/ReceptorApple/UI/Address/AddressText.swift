import ReceptorCore

@MainActor
enum AddressText {
    static let title = "Receptor address"
    static let signIn = "Sign in or sign up"
    static let signInHeading = "Sign in to Receptor"
    static let accountUse = "Your Receptor account lets your AI app reach this \(DeviceWord.noun)."
    static let confirmAbout = "Only continue if this is the account you just signed in with."
    static let link = "Link"
    static let decline = "Not my account"
    static let declined = "That account wasn’t linked. Sign in with a different account."
    static let gettingAddress = "Getting your address…"
    static let linkOtherAccount = "Switch account"
    static let transferWarning = "This \(DeviceWord.noun) moves to the new account."
    static let getCode = "Get a link code"
    static let asking = "Getting a code…"
    static let codeExpired = "That code has expired. Get a new one."
    static let gatewayOff = "Receptor addresses aren’t available right now. Try again later."
    static let unknownPhone = "This \(DeviceWord.noun) isn’t set up any more. Remove it, then set it up again."
    static let codeFailed = "Couldn’t reach the Receptor address. Try again."
    static let giveUp = "Remove this \(DeviceWord.noun)"
    static let giveUpTitle = "Remove this \(DeviceWord.noun) from Receptor?"
    static let giveUpLine = "Agents reaching it through Receptor lose access until you reconnect them."
    static let givingUp = "Removing this \(DeviceWord.noun)…"
    static let giveUpFailed = HostedLink.giveUpFailedText(deviceNoun: DeviceWord.noun)
    static let paused = "Receptor is paused."
    static let copyAddress = "Copy address"
    static let share = "Share"

    static let disclosure = """
        Receptor and Cloudflare could read requests and replies. Only usage counts are kept for free limits. We could act as an agent you’ve connected, within what you allowed it. Only this \(DeviceWord.noun) can connect an agent, give one more access or lift a pause.
        """
    static let passesThrough = "Requests pass through Receptor’s servers."
    static let about = "Agents use this address to reach your \(DeviceWord.noun). \(passesThrough)"

    static let notLinked = "This \(DeviceWord.noun) isn’t linked any more."

    static func describe(_ trouble: AddressTrouble) -> String {
        switch trouble {
        case .notLinked: notLinked
        case .failing(let message): message
        }
    }

    static var linkAgain: String {
        "Link this \(DeviceWord.noun) again"
    }

    static func connection(_ status: HostedLinkState.ConnectionStatus) -> String {
        switch status {
        case .connected: "Connected"
        case .connecting: "Connecting…"
        case .disconnected: "Disconnected"
        }
    }

    static func signInRefused(_ refusal: SignInRefusal) -> String {
        switch refusal {
        case .tookTooLong:
            "That sign-in took too long. Sign in again."
        case .unusable:
            "That sign-in couldn’t be used. Sign in again."
        }
    }

    static func confirm(_ account: String) -> String {
        "Link this \(DeviceWord.noun) to \(account)?"
    }

    static func linkSteps(_ page: String) -> String {
        "In a browser, sign in at \(page), then enter a code from here."
    }

    static func codeExpires(_ time: String) -> String {
        "Works once, until \(time)."
    }
}
