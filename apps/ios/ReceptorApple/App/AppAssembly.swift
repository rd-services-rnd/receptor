import Foundation
import ReceptorCore
import ReceptorProtocol
import UIKit

@MainActor
final class AppAssembly {
    static let serverName = "Receptor"

    private(set) static weak var current: AppAssembly?

    let photoSearch: PhotoSearchAssembly
    var photoSearchModel: PhotoSearchModel { photoSearch.model }
    var photoSearchBackground: PhotoSearchBackgroundWork { photoSearch.background }
    let model: OwnerModel
    let sharedFiles: SharedFilesModel
    let permissionRequests: PermissionRequestsModel
    let activityItems: ActivityItemsModel
    let healthTrends: HealthTrends
    let age: AgeCheck
    let consent: SharingConsent
    let router: PhoneHttpRouter
    let pairing: PairingWindow
    let shortcuts: ShortcutListStore
    let listener: LocalHttpListener?
    let requestNotifier: RequestNotifier
    let wake: PushWake
    let wakeCards: WakeCards
    let usePopUps: UsePopUpModel
    let useNotices: UseNotices
    let address: AddressModel
    let setup: SetupModel
    let addPhone: AddPhoneModel
    let problems: OwnerProblems
    let openAccess: OpenAccessRound

    init(folder: StorageFolder, providers: [any CapabilityProvider], age: AgeCheck = AgeCheck()) {
        self.age = age
        let clock = SystemClock()
        let ids = SystemIds.shared
        let ownerStore = FileOwnerStore(folder: folder)
        let consent = SharingConsent(folder: folder)
        self.consent = consent
        let oauthStore = FileOAuthStore(folder: folder)
        let audit = AuditLog(store: FileAuditStore(folder: folder), clock: clock)
        let fileSharing = FileSharingAssembly(
            folder: folder,
            ownerStore: ownerStore,
            oauthStore: oauthStore,
            clock: clock,
            ids: ids
        )
        let agentLinks = AgentFileLinks(
            links: fileSharing.links,
            audit: audit,
            findAgentName: { oauthStore.findConnection(id: $0)?.name }
        )
        agentLinks.endAndRecordForPausedAgents(in: ownerStore.find())
        fileSharing.removeUnusedCopies()
        let sessions = AgentSessions(instanceId: ids.token())
        let model = OwnerModel(
            ownerStore: ownerStore,
            oauthStore: oauthStore,
            audit: audit,
            biometric: BiometricGate(),
            clock: clock,
            status: FileStatusPublisher(folder: folder)
        )
        model.isBlocked = { age.isBlocked }
        let pairing = PairingWindow(clock: clock)
        let authority = AuthServer(
            store: oauthStore,
            clock: clock,
            onPending: { pending in
                Task { @MainActor in model.showSignIn(pending) }
            },
            gate: { ownerStore.find().pause.isPaused ? OwnerReasons.pause : consent.refusal() },
            log: { action, detail, outcome in
                audit.record(actor: OwnerAuditAction.ownerActor, action: action.rawValue, detail: detail, outcome: outcome)
                if action == .signInToken, outcome == AuditLog.okOutcome {
                    Task { @MainActor in model.checkSignInCompletion() }
                }
            },
            onRemoved: { removed in model.handleRemoval(removed) },
            onReplaced: { replaced in model.handleReplacement(replaced) },
            ids: ids,
            recordInputFailure: AppLog.failureRecorder,
            pairing: pairing
        )
        model.authority = authority
        model.refreshAgents()
        model.pairing = pairing
        model.setupStore = VersionedFileStore(folder: folder, name: .setupProgress, unreadableName: .setupProgressUnreadable)
        let shortcuts = ShortcutListStore(folder: folder)
        let enrolments = KeychainEnrolmentStore(folder: folder)
        let endpoint = RelayEndpoint.find(folder: folder)
        let requestNotifier = RequestNotifier()
        requestNotifier.isBlocked = { age.isBlocked }
        requestNotifier.register()
        self.requestNotifier = requestNotifier
        let isInFront: @MainActor () -> Bool = { UIApplication.shared.applicationState == .active }
        model.onAgentReady = { id, name in
            guard !isInFront() else { return }
            Task { await requestNotifier.post(ConnectedNotice.build(agentId: id, agentName: name)) }
        }
        let requestNotices = RequestNoticeWatch(
            post: { await requestNotifier.post($0) },
            removeAll: { requestNotifier.removeNotices(threadId: RequestNotice.threadId) },
            isInFront: isInFront,
            findShownAskId: { model.shownAskId }
        )
        requestNotices.watchLeaving()
        requestNotices.handleAskChange(nil)
        model.onAskChange = { requestNotices.handleAskChange($0) }
        let sharedFiles = SharedFilesModel(
            shared: fileSharing.shared,
            owner: model,
            ids: ids,
            removeNotice: { requestNotifier.removeNotice(id: $0) }
        )
        let problems = OwnerProblems.build(folder: folder, audit: audit, clock: clock)
        self.problems = problems
        requestNotifier.onProblemTap = { problems.openHome() }
        requestNotifier.onFileRequestTap = { id in sharedFiles.shownRequestId = id }
        self.sharedFiles = sharedFiles
        let permissions = PermissionRequestAssembly.build(folder: folder, owner: model, ids: ids, notifier: requestNotifier)
        permissionRequests = permissions.model
        activityItems = ActivityItemsModel(
            references: fileSharing.references,
            links: fileSharing.links,
            downloads: fileSharing.downloads,
            reader: .buildDefault(sharing: fileSharing),
            owner: model,
            findAddress: { await Self.findLinkAddress(endpoint: endpoint) }
        )
        let fileProviders = CapabilityProviders.buildFileProviders(
            sharing: fileSharing,
            sessions: sessions,
            audit: audit,
            ids: ids,
            findAddress: { await Self.findLinkAddress(endpoint: endpoint) },
            onAsked: { request, agentName in
                await model.cameraPreview?.cancel()
                await sharedFiles.refresh()
                await requestNotifier.post(FileNotice.build(request, agentName: agentName))
            }
        )
        let photoSearch = PhotoSearchAssembly(folder: folder, audit: audit, owner: model, ownerStore: ownerStore, clock: clock)
        self.photoSearch = photoSearch
        let camera = CameraPreview(camera: SystemPhotoCamera())
        camera.isCurrent = { [weak model] id, grant in
            model?.authority?.findConnection(id: id)?.grant == grant
        }
        camera.isAllowed = { [weak model] id in
            guard let model, !model.isBlocked(), model.authority?.isSignedIn(connectionId: id) == true else { return false }
            return model.state.allowsCameraSession(for: id)
        }
        model.cameraPreview = camera
        let ownerProviders = CapabilityProviders.buildOwnerProviders(
            camera: camera,
            photoSearch: photoSearch,
            ownerStore: ownerStore,
            oauthStore: oauthStore,
            audit: audit,
            references: fileSharing.references,
            shortcuts: shortcuts,
            sessions: sessions,
            roots: fileSharing.roots,
            ids: ids,
            readDoctorFacts: { await DoctorProbe.readFacts(problems: problems) },
            findOrigin: { await Self.findHostedOrigin(enrolments, endpoint: endpoint) }
        )
        let healthOwners = FileHealthOwnerStore(folder: folder)
        let asker = OwnerAskFlow(model: model, clock: clock, ids: ids)
        let readMarks = ReadMarks(sessions: sessions, clock: clock)
        let runner = AppCommandRunner(
            ownerStore: ownerStore,
            audit: audit,
            references: fileSharing.references,
            clock: clock,
            providers: providers + ownerProviders + fileProviders + [permissions.provider],
            changes: CapabilityProviders.buildChangeProvider(healthOwners: healthOwners),
            model: model,
            asker: asker,
            readMarks: readMarks,
            deviceNoun: DeviceWord.noun,
            onUse: { Self.showUseOnCard($0) }
        )
        let viewer = AppFileViewer(
            camera: camera,
            roots: fileSharing.roots,
            readOwnerState: { ownerStore.find() },
            audit: audit,
            references: fileSharing.references,
            clock: clock,
            asker: asker,
            onUse: { Self.showUseOnCard($0) }
        )
        let host = ReceptorOnlyToolHost(
            commandRunner: runner,
            fileViewer: viewer,
            readMarks: readMarks,
            recordInputFailure: AppLog.failureRecorder
        )
        let healthFiles = HealthFiles.buildDefault()
        let healthSweep = HealthFileSweep(files: healthFiles, readState: { ownerStore.find() }, clock: clock)
        let mcp = McpServer(
            host: UseRecordingHost(
                host: HealthSweepingHost(host: host, sweep: healthSweep),
                isPaused: { ownerStore.find().isPaused(connectionId: $0) },
                recordUse: { connectionId in
                    authority.recordCallUse(connectionId: connectionId)
                    Task { @MainActor in requestNotifier.removeNotice(id: connectionId) }
                    Self.showUseOnCard(.call(connectionId: connectionId))
                }
            ),
            serverName: Self.serverName,
            serverVersion: AppVersion.find(),
            instructions: ReceptorToolDefs.instructions,
            recordInputFailure: AppLog.failureRecorder
        )
        self.model = model
        self.pairing = pairing
        self.shortcuts = shortcuts
        let router = PhoneHttpRouter(
            isBlocked: { await age.isBlocked },
            mcp: mcp,
            authority: authority,
            readHealth: { authority.buildHealth(isStoreWhole: oauthStore.isWhole) },
            metadata: Self.buildClientMetadataFetch(),
            recordInputFailure: AppLog.failureRecorder,
            recordFailure: AppLog.failureRecorder
        )
        self.router = router
        listener = LocalHttpListener.startInDebugBuild(router: router)
        let context = HostedAddressContext.build(
            folder: folder,
            router: router,
            model: model,
            audit: audit,
            sessions: sessions,
            endpoint: endpoint,
            fileLinks: fileSharing.buildAnswers(
                ownerStore: ownerStore,
                consent: consent,
                audit: audit,
                clock: clock,
                model: model,
                notifier: requestNotifier
            ),
            uploads: fileSharing.buildUploadAnswers(
                ownerStore: ownerStore,
                consent: consent,
                audit: audit,
                clock: clock,
                model: model
            ),
            recordUsageLimit: { await problems.recordUsageLimit($0) }
        )
        let wake = PushWake(
            isBlocked: { age.isBlocked },
            findAddress: { isForeground, onReport in
                await HostedAddress.find(context: context, isForeground: isForeground, onReport: onReport)
            },
            enrolAddress: { granted, isForeground, onReport in
                HostedAddress.enrol(context: context, granted: granted, isForeground: isForeground, onReport: onReport)
            }
        )
        wake.watchForeground()
        wake.watchNetwork()
        let wakeCards = WakeCards(wake: wake, isPaused: { model.state.pause.isPaused })
        wakeCards.watchForeground()
        self.wakeCards = wakeCards
        usePopUps = UsePopUpModel(folder: folder, clock: clock, isAsking: { model.pendingAsk != nil })
        useNotices = UseNotices(
            post: { await requestNotifier.post($0) },
            remove: { requestNotifier.removeNotice(id: UseNotice.id) }
        )
        let cleanup = AgentCleanup(
            sessions: sessions,
            healthOwners: healthOwners,
            agentLinks: agentLinks,
            references: fileSharing.references,
            downloads: fileSharing.downloads,
            sharedFiles: sharedFiles,
            permissionRequests: permissions.model,
            removeNotice: { requestNotifier.removeNotice(id: $0) }
        )
        cleanup.watchConnections(of: model)
        let healthTrends = HealthTrends(
            source: SystemHealthReading(),
            isOn: { model.state.usableDeviceAbilities.contains(.health) },
            buildTimes: { HealthTimes(nowMs: clock.nowMs(), zone: .autoupdatingCurrent) }
        )
        self.healthTrends = healthTrends
        model.onStateChange = { state in
            cleanup.handleStateChange(state)
            healthFiles.sweep(state, nowMs: clock.nowMs())
            healthTrends.clearIfOff(state)
            photoSearch.handleOwnerStateChange(state)
            problems.checkSoon()
        }
        healthSweep.run()
        healthSweep.watchForeground()
        model.onConnectionEnded = { ref in
            guard let link = wake.address?.link else { return }
            Task { await link.sendConnectionEnded(ref) }
        }
        model.onPauseChange = { isPaused in
            if isPaused {
                Task { await wakeCards.clear() }
            }
            Task { await wake.handleOwnerPause(isPaused: isPaused) }
        }
        model.onAskStart = { requestId in
            Task { await wake.handleAskStart(requestId: requestId) }
        }
        self.wake = wake
        address = AddressModel(
            wake: wake,
            endpoint: context.endpoint,
            enrolments: context.store,
            owner: model,
            consent: consent,
            ids: ids,
            clock: clock
        )
        requestNotifier.onConnectedTap = { [address] id in
            guard let result = model.findWaitingQuestion(id) else { return problems.openHome() }
            model.finishSetupLater()
            address.returnRoute = .firstQuestion(result)
        }
        addPhone = AddPhoneModel(
            owner: model, router: router, base: endpoint.gatewayBase,
            findAgents: { await wake.findCurrentAddress()?.link }
        )
        setup = SetupModel(owner: model, address: address, consent: consent, problems: problems)
        model.onSetupFinished = { [address] result in address.returnRoute = .firstQuestion(result) }
        problems.watch(model: model, address: address)
        openAccess = .build(folder: folder, model: model, sharedFiles: sharedFiles, permissionRequests: permissions.model, address: address)
        age.onAccessChange = { [weak self] in
            guard let self else { return }
            if self.age.isBlocked {
                self.model.endWaitingRequests()
                self.sharedFiles.shownRequestId = nil
                self.permissionRequests.shownRequestId = nil
            }
            await self.wake.handleAccessChange()
            if self.age.isBlocked { await self.wakeCards.clear() }
        }
        Self.current = self
    }

    private nonisolated static func buildClientMetadataFetch() -> ClientMetadataFetch {
        let downloader = URLSessionClientMetadataDownload()
        return ClientMetadataFetch(
            resolve: { host in await HostAddressLookup.list(host: host) },
            download: { url, maxBytes in await downloader.download(url, maxBytes: maxBytes) },
            recordFailure: AppLog.failureRecorder
        )
    }

    private static func findLinkAddress(endpoint: RelayEndpoint) async -> FileLinkAddress? {
        guard let route = await current?.wake.address?.link.route else {
            return nil
        }
        return FileLinkAddress(origin: endpoint.gatewayBase, route: route)
    }

    private nonisolated static func findHostedOrigin(_ enrolments: KeychainEnrolmentStore, endpoint: RelayEndpoint) async -> String? {
        guard await enrolments.findEnrolment() != nil else {
            return nil
        }
        return endpoint.gatewayBase
    }
}
