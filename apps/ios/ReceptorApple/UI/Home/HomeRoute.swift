import ReceptorCore

enum HomeRoute: Hashable {
    case agent(String)
    case mode(String)
    case agentActivity(String)
    case ability(IosAbility)
    case setup(stop: Int)
    case firstQuestion(SignInResult)
    case settings
    case address
    case health
    case healthType(HealthType)
}
