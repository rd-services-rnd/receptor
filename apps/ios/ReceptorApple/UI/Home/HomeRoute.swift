import ReceptorCore

enum HomeRoute: Hashable {
    case agent(String)
    case mode(String)
    case agentActivity(String)
    case ability(IosAbility)
    case reconnect(String)
    case connect
    case signIn
    case firstQuestion(SignInResult)
    case settings
    case address
    case health
    case healthType(HealthType)
}
