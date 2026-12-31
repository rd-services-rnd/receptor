public struct SetupAttempt: Codable, Equatable, Hashable, Sendable {
    public enum Start: Codable, Equatable, Hashable, Sendable {
        case firstLaunch
        case question
        case home
        case reconnect(agentId: String)
    }

    public let start: Start
    public let choices: [SetupChoice]
    public let request: SetupRequest?
    private let shownQuestionId: String?

    private init(start: Start, choices: [SetupChoice], shownQuestionId: String?, request: SetupRequest?) {
        self.start = start
        self.choices = choices
        self.shownQuestionId = shownQuestionId
        self.request = request
    }

    public static let firstLaunch = SetupAttempt(start: .firstLaunch, choices: [], shownQuestionId: nil, request: nil)
    public static let home = SetupAttempt(start: .home, choices: [], shownQuestionId: nil, request: nil)

    public static func reconnect(agentId: String, app: ConnectApp) -> SetupAttempt {
        SetupAttempt(start: .reconnect(agentId: agentId), choices: [.app(app)], shownQuestionId: nil, request: nil)
    }

    public var app: ConnectApp? {
        choices.lazy.compactMap(\.app).last
    }

    public var shownQuestion: SetupQuestion? {
        SetupQuestion.find(id: shownQuestionId)
    }

    public var question: SetupQuestion? {
        choices.contains(.pickedQuestion) ? shownQuestion : nil
    }

    public var currentRequest: SetupRequest? {
        request.flatMap { $0.app == app ? $0 : nil }
    }

    public var isWaitingToFinish: Bool {
        currentRequest?.approval != nil
    }

    public var isOnComputer: Bool {
        choices.contains(.computer)
    }

    public var isPickingPhone: Bool {
        choices.last == .replacePhone
    }

    public func isAlreadyAdded(asServerSays isAdded: Bool) -> Bool {
        choices.contains(.alreadyAdded) || ((isAdded || isReconnecting) && !choices.contains(.firstTime))
    }

    public func isFor(clientName: String) -> Bool {
        guard let app else { return isFirstSetUp }
        return app == .other || ConnectApp.find(clientName: clientName) == app
    }

    public func showing(_ question: SetupQuestion?) -> SetupAttempt {
        SetupAttempt(start: start, choices: choices, shownQuestionId: question?.id, request: request)
    }

    public func choosing(_ choice: SetupChoice) -> SetupAttempt {
        guard choices.last != choice else { return self }
        let earlier = choices.filter { $0 != .signInFirst }
        let kept = choice.app.map { app in request?.app == app ? request : nil } ?? request
        return with(choices: earlier + [choice], request: kept)
    }

    public func switchingComputer() -> SetupAttempt {
        isOnComputer ? undoing(.computer) : choosing(.computer)
    }

    public func switchingHistory(asServerSays isAdded: Bool) -> SetupAttempt {
        let next: SetupChoice = isAlreadyAdded(asServerSays: isAdded) ? .firstTime : .alreadyAdded
        let earlier: SetupChoice = next == .firstTime ? .alreadyAdded : .firstTime
        return choices.contains(earlier) ? undoing(earlier) : choosing(next)
    }

    public func undoing(_ choice: SetupChoice) -> SetupAttempt {
        keeping(choices.filter { $0 != choice })
    }

    func keeping(_ choices: [SetupChoice]) -> SetupAttempt {
        with(choices: choices, request: request)
    }

    public func withRequest(_ request: SetupRequest?) -> SetupAttempt {
        with(choices: choices, request: request)
    }

    public var isFirstSetUp: Bool {
        start == .firstLaunch || start == .question
    }

    public func openingFromHome() -> SetupAttempt {
        guard start == .firstLaunch else { return self }
        return SetupAttempt(start: .question, choices: choices, shownQuestionId: shownQuestionId, request: request)
    }

    public var cardTitle: String {
        switch app {
        case nil: "Finish setting up"
        case .other: "Finish connecting your AI app"
        case .some(let app): "Finish connecting \(app.label)"
        }
    }

    var asksForAQuestion: Bool {
        isFirstSetUp && !choices.contains(where: \.answersTheQuestion)
    }

    public var isReconnecting: Bool {
        reconnectingId != nil
    }

    public var reconnectingId: String? {
        guard case .reconnect(let agentId) = start else { return nil }
        return agentId
    }

    var withoutApp: SetupAttempt {
        keeping(choices.filter(\.answersTheQuestion))
    }

    private func with(choices: [SetupChoice], request: SetupRequest?) -> SetupAttempt {
        SetupAttempt(start: start, choices: choices, shownQuestionId: shownQuestionId, request: request)
    }
}
