import Observation
import ReceptorCore

@MainActor
@Observable
final class AddPhoneModel {
    private(set) var step: AddPhoneStep?
    private(set) var notice: String?
    private(set) var isAdding = false
    var isPicking = false

    var isChoosing: Bool {
        if case .choose = step { true } else { false }
    }

    @ObservationIgnored private let owner: OwnerModel
    @ObservationIgnored private let router: PhoneHttpRouter
    @ObservationIgnored private let base: String
    @ObservationIgnored private let findAgents: @MainActor () async -> (any PhoneAgentsPort)?

    init(
        owner: OwnerModel,
        router: PhoneHttpRouter,
        base: String,
        findAgents: @escaping @MainActor () async -> (any PhoneAgentsPort)?
    ) {
        self.owner = owner
        self.router = router
        self.base = base
        self.findAgents = findAgents
    }

    func check(_ app: ConnectApp) async {
        guard !isAdding else { return }
        step = nil
        notice = nil
        isPicking = false
        await refresh(app)
    }

    func add(replacing phone: AgentPhone? = nil) async {
        guard case .choose(let choice) = step, !isAdding, let agents = await findAgents() else { return }
        isAdding = true
        notice = nil
        owner.phoneAsk = AddPhoneAsk(choice, replacing: phone, model: DeviceWord.model, lastSeen: phone.map(LastSeenText.build))
        let outcome = await PhoneAddition(agents: agents, router: router, base: base).run(choice, replacing: phone)
        isPicking = false
        switch outcome {
        case .added: step = .isHere
        case .cancelled: break
        case .refused, .unsupported, .lost: await refresh(choice.app)
        }
        if step != .isHere {
            notice = AddPhoneText(app: choice.app, model: DeviceWord.model).buildNotice(outcome)
        }
        isAdding = false
    }

    func findPlace(in app: ConnectApp) async -> QuestionPlace? {
        guard app.host != nil, case .done(let agents) = await findAgents()?.listAgents() else { return nil }
        return .find(in: agents, app: app, model: DeviceWord.model)
    }

    func buildAgentsLink(for app: ConnectApp) -> ConnectLink? {
        app.buildAgentsLink(gatewayBase: base)
    }

    private func refresh(_ app: ConnectApp) async {
        let answer = await findAgents()?.listAgents() ?? .lost
        guard !Task.isCancelled else { return }
        step = .decide(answer, app: app)
        if case .choose = step { owner.forgetUnusedAddition() }
    }
}
