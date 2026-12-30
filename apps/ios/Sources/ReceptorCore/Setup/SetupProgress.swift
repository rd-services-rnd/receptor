public struct SetupProgress: VersionedFileContent {
    public static let currentVersion = 1
    public static let empty = SetupProgress(isStarted: false, questionId: nil, app: nil)

    public let isStarted: Bool
    public let app: ConnectApp?
    private let questionId: String?

    private init(isStarted: Bool, questionId: String?, app: ConnectApp?) {
        self.isStarted = isStarted
        self.questionId = questionId
        self.app = app
    }

    public static func start(_ question: SetupQuestion?) -> SetupProgress {
        SetupProgress(isStarted: true, questionId: question?.id, app: nil)
    }

    public func choosing(_ app: ConnectApp) -> SetupProgress {
        isStarted ? SetupProgress(isStarted: true, questionId: questionId, app: app) : self
    }

    public var question: SetupQuestion? {
        SetupQuestion.find(id: questionId)
    }
}
