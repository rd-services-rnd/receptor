import ReceptorCore

enum SignInStage: Equatable {
    case match
    case access
    case approved(SignInResult)
    case mismatch
    case declined
}

struct SignInResult: Hashable {
    let name: String
    let app: ConnectApp
    let mode: ModeOption
    let abilities: [IosAbility]
    let question: SetupQuestion?

    var askLabel: String {
        abilities.isEmpty ? "Let \(name) help you choose" : asked?.askLabel ?? "Ask your first question"
    }

    var accessLine: String? {
        guard !abilities.isEmpty else {
            return nil
        }
        let shared = abilities.count > 3
            ? Plural.build(abilities.count, "ability", "abilities")
            : NameList.build(abilities.map(\.label))
        return "\(shared) · \(mode.label)"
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
        guard let mode = ModeOption.find(agent.access.record.view) else {
            return nil
        }
        self.init(
            name: agent.name,
            app: .find(clientName: agent.clientName),
            mode: mode,
            abilities: AbilityGroup.sort(agent.access.abilities),
            question: question
        )
    }
}
