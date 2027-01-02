import Foundation
import ReceptorCore
import ReceptorProtocol

struct StatusProvider: CapabilityProvider {
    static let onWord = "on"
    static let offWord = "off"
    static let pausedWord = "paused"
    static let noneWord = "none"
    static let changesKey = "changes"
    static let moreText = "receptor status --all"

    let readOwnerState: @Sendable () -> OwnerState
    let listConnections: @Sendable () -> [Connection]
    let accessSources: [IosAbility: any IosAccessSource]
    let version: String
    let environment: CommandEnvironment
    let readPhotoSearch: @Sendable () -> PhotoSearchSettings

    init(
        readOwnerState: @escaping @Sendable () -> OwnerState,
        listConnections: @escaping @Sendable () -> [Connection],
        accessSources: [IosAbility: any IosAccessSource], version: String, environment: CommandEnvironment,
        readPhotoSearch: @escaping @Sendable () -> PhotoSearchSettings = { PhotoSearchSettings() }
    ) {
        self.readOwnerState = readOwnerState
        self.listConnections = listConnections
        self.accessSources = accessSources
        self.version = version
        self.environment = environment
        self.readPhotoSearch = readPhotoSearch
    }

    var commands: Set<IosCommand> {
        [.status, .perms]
    }

    func run(_ call: IosCommandCall, caller: CommandCaller) async -> CommandOutcome {
        await CapabilityRun.run(call, caller: caller, environment: environment) { printer in
            await accessSources[.agentNotifications]?.refresh()
            let state = readOwnerState()
            switch call.command {
            case .perms:
                let records = IosAbility.allCases.compactMap { buildPermission($0, state: state, connectionId: caller.connectionId) }
                return try printer.emitList(records, environment: environment)
            default:
                return printer.emit(buildStatus(state, caller: caller, isAll: call.args.hasFlag("all")))
            }
        }
    }

    func buildStatus(_ state: OwnerState, caller: CommandCaller, isAll: Bool) -> CommandRecord {
        let agent = state.findAgent(caller.connectionId)
        let usable = IosAbility.allCases.filter { state.usableDeviceAbilities.contains($0) && agent?.abilities.contains($0) == true }
        let name = listConnections().first { $0.id == caller.connectionId }?.name ?? caller.agentName
        let record = agent?.record
        return CommandRecord([
            "access": .string(state.pause.isPaused ? Self.pausedWord : Self.onWord),
            CommandConstants.statusPausedField: agent?.pause.isPaused == true ? .bool(true) : nil,
            AgentModeChoice.statusKey: record.map { .string($0.view.key) },
            CodeAccess.statusKey: record.map { .string($0.settings.code.rawValue) },
            InternetAccess.statusKey: record.map { .string($0.settings.internet.rawValue) },
            "you": record.map { .string("\(name) (\($0.view.label))") },
            "abilities": .string(usable.isEmpty ? Self.noneWord : usable.map(\.key).joined(separator: ", ")),
            PhotoSearchSettings.statusKey: .string(readPhotoSearch().toStatusLine()),
            Self.changesKey: agent.map { .string($0.record.settings.canAct ? Self.onWord : Self.offWord) },
            "version": isAll ? .string(version) : nil,
            "more": isAll ? nil : .string(Self.moreText),
        ])
    }

    func buildPermission(_ ability: IosAbility, state: OwnerState, connectionId: String) -> CommandRecord? {
        guard let access = accessSources[ability].flatMap({ AbilityAccess.find($0.findAccess()) }) else {
            return nil
        }
        return CommandRecord([
            "ability": .string(ability.key),
            "name": .string(ability.label),
            "access": .string(access.key),
            "phone": .string(state.usableDeviceAbilities.contains(ability) ? Self.onWord : Self.offWord),
            "agent": .string(state.findAgent(connectionId)?.abilities.contains(ability) == true ? Self.onWord : Self.offWord),
        ])
    }
}
