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
            return .build(
                state: model.state,
                agents: model.agents,
                link: current?.linkReading ?? .noAddress,
                isLowPowerOn: WakeReading.isLowPowerOn,
                backgroundRefresh: WakeReading.backgroundRefresh
            ) {
                accessSources[$0]?.findAccess()
            }
        }
        model.accessAsker.onAnswer = { [weak self] in self?.checkSoon() }
        model.onAgentsChange = { [weak self] in self?.checkSoon() }
        address.onLinkStateChange = { [weak self] in self?.checkSoon() }
        address.wake.onAddressEnd = { [weak self] in self?.checkSoon() }
        checkOn([UIApplication.didBecomeActiveNotification] + WakeReading.changes)
        checkSoon()
    }

    func checkOn(_ names: [Notification.Name]) {
        for name in names {
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated { self?.checkSoon() }
            }
        }
    }
}

extension DeviceReading {
    static func build(
        state: OwnerState,
        agents: [AgentSummary],
        link: LinkReading,
        isLowPowerOn: Bool,
        backgroundRefresh: BackgroundRefresh,
        findAccess: (IosAbility) -> IosAccess?
    ) -> DeviceReading {
        DeviceReading(
            facts: ProblemFacts(
                link: link,
                signedOut: agents.filter { $0.signIn == .signedOut }.map { NamedAgent(id: $0.id, name: $0.name) },
                accessOff: IosAccess.listRefused(among: AbilityGroup.sort(state.usableDeviceAbilities), findAccess: findAccess),
                isLowPowerOn: isLowPowerOn,
                backgroundRefresh: backgroundRefresh
            ),
            canTell: state.canTellProblems
        )
    }
}
