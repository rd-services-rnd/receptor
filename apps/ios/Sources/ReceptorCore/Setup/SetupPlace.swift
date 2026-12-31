public struct WaitingQuestion: Codable, Equatable, Hashable, Sendable {
    public let connectionId: String
    private let questionId: String?

    public init(connectionId: String, question: SetupQuestion?) {
        self.connectionId = connectionId
        questionId = question?.id
    }

    public var question: SetupQuestion? {
        SetupQuestion.find(id: questionId)
    }
}

public struct SetupPlace: VersionedFileContent {
    private struct FirstVersion: Decodable {
        let isStarted: Bool
        let questionId: String?
        let app: ConnectApp?
        let endsWhenDone: Bool?
    }

    public static let currentVersion = 2
    public static let empty = SetupPlace(attempt: nil, isPutOff: false, waitingQuestion: nil)

    public let attempt: SetupAttempt?
    public let isPutOff: Bool
    public let waitingQuestion: WaitingQuestion?

    private init(attempt: SetupAttempt?, isPutOff: Bool, waitingQuestion: WaitingQuestion?) {
        self.attempt = attempt
        self.isPutOff = isPutOff
        self.waitingQuestion = waitingQuestion
    }

    public static func upgrade(_ file: EarlierVersionedFile) throws -> SetupPlace? {
        guard file.version == 1 else { return nil }
        let earlier = try file.parseContent(as: FirstVersion.self)
        guard earlier.isStarted else { return .empty }
        let question = SetupQuestion.find(id: earlier.questionId)
        let asked = SetupAttempt.firstLaunch.showing(question).choosing(question == nil ? .helpMeChoose : .pickedQuestion)
        let app = earlier.endsWhenDone == true ? earlier.app : nil
        return empty.opening(app.map { asked.choosing(.app($0)) } ?? asked)
    }

    public func findShownAttempt(isSetUp: Bool) -> SetupAttempt? {
        guard let attempt else { return isSetUp ? nil : .firstLaunch }
        return isPutOff ? nil : attempt
    }

    public var laterAttempt: SetupAttempt? {
        isPutOff ? attempt : nil
    }

    public func findAttemptToContinue(waitingClients: [String]) -> SetupAttempt? {
        laterAttempt.flatMap { later in waitingClients.contains(where: later.isFor(clientName:)) ? nil : later }
    }

    public func isSettingUp(besides connectionId: String) -> Bool {
        attempt.map { $0.app != nil && $0.reconnectingId != connectionId } ?? false
    }

    public func opening(_ attempt: SetupAttempt) -> SetupPlace {
        SetupPlace(attempt: attempt, isPutOff: false, waitingQuestion: waitingQuestion)
    }

    public func choosingApp() -> SetupPlace {
        opening((laterAttempt ?? .home).withoutApp)
    }

    public func continuing() -> SetupPlace {
        attempt.map { opening($0.openingFromHome()) } ?? self
    }

    public func puttingOff() -> SetupPlace {
        let kept = attempt?.isReconnecting == true ? nil : attempt?.openingFromHome()
        return SetupPlace(attempt: kept, isPutOff: kept != nil, waitingQuestion: waitingQuestion)
    }

    public func leaving() -> SetupPlace {
        attempt?.isFirstSetUp == false ? withoutAttempt : puttingOff()
    }

    public func asking(_ request: SetupRequest?) -> SetupPlace {
        SetupPlace(attempt: attempt?.withRequest(request), isPutOff: isPutOff, waitingQuestion: waitingQuestion)
    }

    public func changingRequest(_ id: String, _ change: (SetupRequest) -> SetupRequest) -> SetupPlace {
        guard let request = attempt?.request, request.id == id else { return self }
        return asking(change(request))
    }

    public func checkingRequest(findConnection: (String) -> Connection?, nowMs: Int64) -> SetupPlace {
        guard let request = attempt?.request else { return self }
        let connection = request.approval.flatMap { findConnection($0.connectionId) }
        let checked = request.checking(isStillOpen: false, connection: connection, nowMs: nowMs)
        guard case .connected(let connectionId) = checked.state else { return asking(checked) }
        return finishing(connectionId: connectionId)
    }

    public func finishing(connectionId: String) -> SetupPlace {
        guard let attempt else { return self }
        let next = attempt.isFirstSetUp ? WaitingQuestion(connectionId: connectionId, question: attempt.question) : waitingQuestion
        return SetupPlace(attempt: nil, isPutOff: false, waitingQuestion: next)
    }

    private var withoutAttempt: SetupPlace {
        SetupPlace(attempt: nil, isPutOff: false, waitingQuestion: waitingQuestion)
    }

    public func forgettingQuestion(of connectionId: String) -> SetupPlace {
        guard waitingQuestion?.connectionId == connectionId else { return self }
        return SetupPlace(attempt: attempt, isPutOff: isPutOff, waitingQuestion: nil)
    }

    public func settling(isSetUp: Bool, agents: [SetupAgent]) -> SetupPlace {
        guard isSetUp, let attempt, attempt.isFirstSetUp, attempt.request == nil else { return self }
        guard let agent = agents.last(where: { $0.app == attempt.app }) else { return withoutAttempt }
        return agent.isSignedIn ? finishing(connectionId: agent.connectionId) : puttingOff()
    }
}

public struct SetupAgent: Equatable, Sendable {
    public let connectionId: String
    public let app: ConnectApp
    public let isSignedIn: Bool

    public init(connectionId: String, app: ConnectApp, isSignedIn: Bool) {
        self.connectionId = connectionId
        self.app = app
        self.isSignedIn = isSignedIn
    }
}
