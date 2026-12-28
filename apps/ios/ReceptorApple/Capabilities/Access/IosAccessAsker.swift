import ReceptorCore

@MainActor
final class IosAccessAsker {
    private let sources: [IosAbility: any IosAccessSource]
    private let activity: AppActivity
    var onAnswer: (@MainActor () -> Void)?

    init(sources: [IosAbility: any IosAccessSource], activity: AppActivity = AppActivity()) {
        self.sources = sources
        self.activity = activity
    }

    static func buildDefault() -> IosAccessAsker {
        IosAccessAsker(sources: CapabilityProviders.buildAccessSources().merging([.health: HealthRequestSource()]) { $1 })
    }

    func findAccess(_ ability: IosAbility) async -> IosAccess {
        let source = getSource(ability)
        await source.refresh()
        return source.findAccess()
    }

    func askIfNeverAsked(_ ability: IosAbility) async -> IosAccessVerdict {
        let known = IosAccessVerdict.decide(await findAccess(ability))
        guard known == .notAnswered else {
            return known
        }
        guard await waitUntilActive() else {
            return .notAnswered
        }
        let verdict = IosAccessVerdict.decide(await getSource(ability).askAccess())
        onAnswer?()
        _ = await waitUntilActive()
        return verdict
    }

    func waitUntilActive() async -> Bool {
        let isActive = await activity.waitUntilActive()
        if !isActive {
            AppLog.record(.iosAccessAskNotActive)
        }
        return isActive
    }

    private func getSource(_ ability: IosAbility) -> any IosAccessSource {
        sources[ability] ?? NoIosPermission()
    }
}
