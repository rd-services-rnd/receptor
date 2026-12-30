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

    var heading: String {
        abilities.isEmpty ? "Let \(name) help you choose" : "Your first question"
    }

    var askLabel: String {
        abilities.isEmpty ? heading : asked?.askLabel ?? "Ask your first question"
    }

    var askLine: String {
        "“\(asked?.text ?? prompt)”"
    }

    private var asked: SetupQuestion? {
        SetupPrompt.findAnswerable(question, shared: abilities)
    }

    @MainActor var summary: String {
        abilities.isEmpty
            ? "It can’t see anything on this \(DeviceWord.noun) yet."
            : "\(mode.label). It can use \(NameList.build(abilities.map(\.label)))."
    }

    var prompt: String {
        SetupPrompt.build(question: question, shared: abilities, example: \.examplePrompt)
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
