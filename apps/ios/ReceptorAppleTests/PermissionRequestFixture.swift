import ReceptorCore
@testable import Receptor

@MainActor
struct PermissionRequestFixture {
    let access: AskOnSwitchFixture
    let store: VersionedFileStore<PermissionRequestLog>
    let model: PermissionRequestsModel
    let provider: PermissionRequestProvider

    init(
        _ access: AskOnSwitchFixture,
        agents: [String: Set<IosAbility>] = ["c1": []],
        device: Set<IosAbility> = []
    ) {
        self.access = access
        access.connect(agents, device: device)
        store = Self.buildStore(access.temporary.folder)
        let ownerStore = access.model.ownerStore
        let usable = UsableAbilities(
            readOwnerState: { ownerStore.find() },
            accessSources: access.fakes.mapValues { FakeAccessSource(fake: $0) }
        )
        let model = PermissionRequestsModel(store: store, usable: usable, owner: access.model) { _ in }
        self.model = model
        provider = PermissionRequestProvider(
            store: store,
            usable: usable,
            ids: SystemIds.build(),
            audit: access.model.audit,
            onAsked: { _, _ in await model.refresh() },
            environment: CapabilityFixture.buildEnvironment()
        )
    }

    static func buildStore(_ folder: StorageFolder) -> VersionedFileStore<PermissionRequestLog> {
        VersionedFileStore(folder: folder, name: .permissionRequests, unreadableName: .permissionRequestsUnreadable)
    }

    static func buildModel(owner: OwnerModel, folder: StorageFolder) -> PermissionRequestsModel {
        let ownerStore = owner.ownerStore
        return PermissionRequestsModel(
            store: buildStore(folder),
            usable: UsableAbilities(readOwnerState: { ownerStore.find() }, accessSources: [:]),
            owner: owner
        ) { _ in }
    }

    func ask(_ abilities: String..., caller: CommandCaller = CapabilityFixture.caller) async throws -> CommandOutcome {
        try await CapabilityFixture.run(
            provider,
            ["perms", "request"] + abilities + ["--why", "to plan the week", "--json"],
            caller: caller
        )
    }

    func listAudit() -> [String] {
        access.model.audit.recent(limit: 20).map { "\($0.actor) \($0.action) \($0.detail) \($0.outcome)" }
    }
}
