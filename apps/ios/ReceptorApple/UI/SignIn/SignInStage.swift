import ReceptorCore

enum SignInStage: Equatable {
    case match
    case access
    case approved(SignInResult)
    case mismatch
    case declined
}

struct SignInResult: Equatable {
    let name: String
    let app: ConnectApp
    let mode: ModeOption
    let abilities: [IosAbility]
    let question: SetupQuestion?

    @MainActor var summary: String {
        abilities.isEmpty
            ? "It can’t see anything on this \(DeviceWord.noun) yet."
            : "\(mode.label). It can use \(NameList.build(abilities.map(\.label)))."
    }

    var prompt: String {
        SetupPrompt.build(question: question, shared: abilities, example: \.examplePrompt)
    }
}
