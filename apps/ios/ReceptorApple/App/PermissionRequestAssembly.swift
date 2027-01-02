import ReceptorCore

@MainActor
struct PermissionRequestAssembly {
    let model: PermissionRequestsModel
    let provider: PermissionRequestProvider

    static func build(folder: StorageFolder, owner: OwnerModel, ids: Ids, notifier: RequestNotifier) -> PermissionRequestAssembly {
        let ownerStore = owner.ownerStore
        let store = VersionedFileStore<PermissionRequestLog>(
            folder: folder, name: .permissionRequests, unreadableName: .permissionRequestsUnreadable
        )
        let usable = UsableAbilities(
            readOwnerState: { ownerStore.find() },
            accessSources: CapabilityProviders.buildAccessSources()
        )
        let model = PermissionRequestsModel(store: store, usable: usable, owner: owner) { notifier.removeNotice(id: $0) }
        notifier.onPermissionRequestTap = { id in model.shownRequestId = id }
        let provider = PermissionRequestProvider(
            store: store,
            usable: usable,
            ids: ids,
            audit: owner.audit,
            onAsked: { request, agentName in
                await owner.cameraPreview?.cancel()
                await model.refresh()
                await notifier.post(PermissionNotice.build(request, agentName: agentName))
            },
            environment: CapabilityProviders.buildEnvironment()
        )
        return PermissionRequestAssembly(model: model, provider: provider)
    }
}
