public struct SetupFacts: Equatable, Sendable {
    public let attempt: SetupAttempt
    public let progress: HostedAddressProgress
    public let isPaused: Bool
    public let isSharingAllowed: Bool
    public let areNoticesUndecided: Bool

    public init(
        attempt: SetupAttempt,
        progress: HostedAddressProgress,
        isPaused: Bool,
        isSharingAllowed: Bool,
        areNoticesUndecided: Bool
    ) {
        self.attempt = attempt
        self.progress = progress
        self.isPaused = isPaused
        self.isSharingAllowed = isSharingAllowed
        self.areNoticesUndecided = areNoticesUndecided
    }

    public var shownChoices: [SetupChoice] {
        let choices = progress.isLinked ? attempt.choices.filter { $0 != .signInFirst } : attempt.choices
        guard case .connect = SetupPage.decide(self) else {
            return choices.filter { !$0.changesOnlyTheSteps }
        }
        return choices
    }

    public var stops: [Int] {
        Array(firstStop...shownChoices.count)
    }

    public var canFinishLater: Bool {
        SetupPage.decide(self).canFinishLater && !attempt.isReconnecting
    }

    public func goingBack(to stop: Int) -> SetupAttempt? {
        stop < firstStop ? nil : keeping(stop).attempt
    }

    private var firstStop: Int {
        attempt.isReconnecting ? 1 : 0
    }

    public func keeping(_ count: Int) -> SetupFacts {
        SetupFacts(
            attempt: attempt.keeping(Array(shownChoices.prefix(count))),
            progress: progress,
            isPaused: isPaused,
            isSharingAllowed: isSharingAllowed,
            areNoticesUndecided: areNoticesUndecided
        )
    }
}

public enum SetupPage: Equatable, Hashable, Sendable {
    case question
    case chooseApp
    case paused
    case signIn
    case link
    case allowSharing
    case offerNotices(app: ConnectApp)
    case connect(app: ConnectApp, url: String)

    public static func decide(_ facts: SetupFacts) -> SetupPage {
        let attempt = facts.attempt
        let isSigningInFirst = attempt.choices.last == .signInFirst && !facts.progress.isLinked
        if !isSigningInFirst {
            guard !attempt.asksForAQuestion else { return .question }
            guard attempt.app != nil else { return .chooseApp }
        }
        guard !facts.isPaused else { return .paused }
        guard case .ready(let url, true, _) = facts.progress, let app = attempt.app else {
            return facts.progress.isWaitingToSignIn ? .signIn : .link
        }
        guard facts.isSharingAllowed else { return .allowSharing }
        return facts.areNoticesUndecided && !attempt.isReconnecting ? .offerNotices(app: app) : .connect(app: app, url: url)
    }

    public var canFinishLater: Bool {
        switch self {
        case .question, .chooseApp: false
        case .paused, .signIn, .link, .allowSharing, .offerNotices, .connect: true
        }
    }
}

extension HostedAddressProgress {
    public var isLinked: Bool {
        guard case .ready(_, let isLinked, _) = self else { return false }
        return isLinked
    }

    var isWaitingToSignIn: Bool {
        switch self {
        case .signedOut, .failed: true
        case .confirming, .gettingAddress, .ready: false
        }
    }
}
