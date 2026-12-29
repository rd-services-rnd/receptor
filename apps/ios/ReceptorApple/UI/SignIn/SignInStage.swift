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
    let mode: ModeOption
    let abilities: [IosAbility]
}
