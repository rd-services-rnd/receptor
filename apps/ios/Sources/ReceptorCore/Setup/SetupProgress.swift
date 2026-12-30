public struct SetupProgress: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = SetupProgress(isStarted: false, questionId: nil, app: nil)

    public let isStarted: Bool
    public let app: ConnectApp?
    private let questionId: String?
    private let endsWhenDone: Bool?

    private init(isStarted: Bool, questionId: String?, app: ConnectApp?) {
        self.isStarted = isStarted
        self.questionId = questionId
        self.app = app
        endsWhenDone = isStarted ? true : nil
    }

    public static func start(_ question: SetupQuestion?) -> SetupProgress {
        SetupProgress(isStarted: true, questionId: question?.id, app: nil)
    }

    public func choosing(_ app: ConnectApp) -> SetupProgress {
        isStarted ? SetupProgress(isStarted: true, questionId: questionId, app: app) : self
    }

    public func upgrading(isSetUp: Bool) -> SetupProgress {
        guard isStarted, endsWhenDone == nil else { return self }
        return isSetUp ? .empty : SetupProgress(isStarted: true, questionId: questionId, app: app)
    }

    public var question: SetupQuestion? {
        SetupQuestion.find(id: questionId)
    }
}
