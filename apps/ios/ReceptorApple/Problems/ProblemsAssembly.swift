import Foundation
import ReceptorCore
import UIKit

extension OwnerProblems {
    static func build(folder: StorageFolder, audit: AuditLog, clock: any Clock) -> OwnerProblems {
        OwnerProblems(
            store: VersionedFileStore(folder: folder, name: .problems, unreadableName: .problemsUnreadable),
            notifier: ProblemNotifier(clock: clock),
            clock: clock,
            verifyActivity: { audit.verify() }
        )
    }

    func watch(model: OwnerModel, address: AddressModel) {
        let accessSources = CapabilityProviders.buildAccessSources()
        readDevice = {
            await accessSources[.agentNotifications]?.refresh()
            let current = await address.wake.findCurrentAddress()
            model.refreshAgents()
            return .build(state: model.state, agents: model.agents, link: current?.linkReading ?? .noAddress) {
                accessSources[$0]?.findAccess()
            }
        }
        model.accessAsker.onAnswer = { [weak self] in self?.checkSoon() }
        model.onAgentsChange = { [weak self] in self?.checkSoon() }
        address.onLinkStateChange = { [weak self] in self?.checkSoon() }
        address.wake.onAddressEnd = { [weak self] in self?.checkSoon() }
        NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.checkSoon() }
        }
        checkSoon()
    }
}

extension DeviceReading {
    static func build(
        state: OwnerState,
        agents: [AgentSummary],
        link: LinkReading,
        findAccess: (IosAbility) -> IosAccess?
    ) -> DeviceReading {
        DeviceReading(
            facts: ProblemFacts(
                link: link,
                signedOut: agents.filter { $0.signIn == .signedOut }.map { NamedAgent(id: $0.id, name: $0.name) },
                accessOff: IosAccess.listRefused(among: AbilityGroup.sort(state.usableDeviceAbilities), findAccess: findAccess)
            ),
            canTell: !state.pause.isPaused && state.hasFinishedWelcome
        )
    }
}
