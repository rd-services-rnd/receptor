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
        return empty.opening(earlier.app.map { asked.choosing(.app($0)) } ?? asked)
    }

    public func findShownAttempt(isSetUp: Bool) -> SetupAttempt? {
        guard let attempt else { return isSetUp ? nil : .firstLaunch }
        return isPutOff ? nil : attempt
    }

    public func opening(_ attempt: SetupAttempt) -> SetupPlace {
        SetupPlace(attempt: attempt, isPutOff: false, waitingQuestion: waitingQuestion)
    }

    public func continuing() -> SetupPlace {
        attempt.map { opening($0.openingFromHome()) } ?? self
    }

    public func puttingOff() -> SetupPlace {
        SetupPlace(attempt: attempt?.openingFromHome(), isPutOff: attempt != nil, waitingQuestion: waitingQuestion)
    }

    public func leaving(isSetUp: Bool) -> SetupPlace {
        guard isSetUp else { return puttingOff() }
        return SetupPlace(attempt: nil, isPutOff: false, waitingQuestion: waitingQuestion)
    }

    public func finishing(connectionId: String) -> SetupPlace {
        guard let attempt else { return self }
        let next = attempt.isFirstSetUp ? WaitingQuestion(connectionId: connectionId, question: attempt.question) : waitingQuestion
        return SetupPlace(attempt: nil, isPutOff: false, waitingQuestion: next)
    }

    public func forgettingQuestion() -> SetupPlace {
        SetupPlace(attempt: attempt, isPutOff: isPutOff, waitingQuestion: nil)
    }

    public func settling(isSetUp: Bool, agents: [SetupAgent]) -> SetupPlace {
        guard isSetUp, let attempt, attempt.isFirstSetUp else { return self }
        guard let agent = agents.last(where: { $0.app == attempt.app }) else { return leaving(isSetUp: true) }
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
