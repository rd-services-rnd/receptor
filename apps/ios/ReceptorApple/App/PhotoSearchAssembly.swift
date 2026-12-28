import ReceptorCore

struct PhotoSearchAssembly: Sendable {
    private let index: PhotoSearchIndex
    let settingsStore: FilePhotoSearchSettingsStore
    let model: PhotoSearchModel
    let background: PhotoSearchBackgroundWork
    let search: PhotoSearchProvider
    let sheet: PhotoSheetProvider

    @MainActor
    init(folder: StorageFolder, audit: AuditLog, owner: OwnerModel, ownerStore: FileOwnerStore, clock: any ReceptorCore.Clock) {
        let settingsStore = FilePhotoSearchSettingsStore(folder: folder)
        self.settingsStore = settingsStore
        let library = SystemPhotoSearchLibrary()
        let scheduler = SystemPhotoBackgroundScheduler()
        let index = PhotoSearchIndex(
            settingsStore: settingsStore, storage: PhotoIndexDatabase(folder: folder),
            library: library, analyzer: VisionPhotoAnalyzer(library: library),
            networkCheck: SystemPhotoNetworkCheck(), clock: clock,
            isPhotosEnabled: { ownerStore.find().usableDeviceAbilities.contains(.photos) },
            onScheduleChanged: { PhotoSearchBackgroundWork.syncSchedule(isAnyOn: $0, scheduler: scheduler) }
        )
        self.index = index
        let background = PhotoSearchBackgroundWork(index: index, scheduler: scheduler)
        self.background = background
        let actions = PhotoSearchOwnerActions(
            index: index, audit: audit, biometric: owner.biometric,
            onWorkNeeded: { background.startForegroundWork() }
        )
        let model = PhotoSearchModel(index: index, actions: actions, onActivityChanged: { [weak owner] in owner?.refresh() })
        self.model = model
        let environment = CapabilityProviders.buildEnvironment()
        search = PhotoSearchProvider(index: index, library: library, environment: environment)
        sheet = PhotoSheetProvider(
            builder: PhotoSheetBuilder(library: library, clock: clock), library: library, environment: environment
        )
        background.watchForeground()
        Task(priority: .utility) {
            _ = await index.retryPendingDeletion()
            await model.refresh()
            await background.syncCurrentSchedule()
        }
    }

    @MainActor
    func handleOwnerStateChange(_ state: OwnerState) {
        let isOn = state.usableDeviceAbilities.contains(.photos)
        if !isOn { background.stopForegroundWork() }
        Task(priority: .utility) { await index.handlePhotosEnabledChanged(isOn) }
    }
}
