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

    var prompt: String {
        SetupPrompt.build(question: question, shared: abilities, example: \.examplePrompt)
    }
}
