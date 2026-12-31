import ReceptorCore

enum SignInStage: Equatable {
    case match
    case access
    case approved(SignInResult)
    case mismatch
}

struct SignInResult: Hashable {
    let connectionId: String
    let name: String
    let app: ConnectApp
    let abilities: [IosAbility]
    let question: SetupQuestion?

    func buildAskLabel(isNamed: Bool) -> String {
        abilities.isEmpty
            ? "Let \(name) help you choose"
            : SetupQuestion.buildAskLabel(asked, agentName: isNamed ? name : nil)
    }

    @MainActor
    var askLine: String {
        "“\(asked?.text ?? prompt)”"
    }

    private var asked: SetupQuestion? {
        SetupPrompt.findAnswerable(question, shared: abilities)
    }

    @MainActor
    var prompt: String {
        buildPrompt(on: nil)
    }

    @MainActor
    func buildPrompt(on place: QuestionPlace?) -> String {
        SetupPrompt.build(question: question, shared: abilities, on: place ?? .model(DeviceWord.model), example: \.examplePrompt)
    }
}

extension SignInResult {
    init?(agent: AgentSummary, question: SetupQuestion?) {
        guard ModeOption.find(agent.access.record.view) != nil else {
            return nil
        }
        self.init(
            connectionId: agent.id,
            name: agent.name,
            app: .find(clientName: agent.clientName),
            abilities: AbilityGroup.sort(agent.access.abilities),
            question: question
        )
    }
}
