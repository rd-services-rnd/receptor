import Foundation
import Observation
import ReceptorCore

@MainActor
@Observable
final class OwnerModel {
    @ObservationIgnored weak var cameraPreview: CameraPreview?
    static let recentActivityLimit = 200

    private(set) var state: OwnerState {
        didSet {
            publishStatus()
            if state.pause.isPaused != oldValue.pause.isPaused {
                onPauseChange?(state.pause.isPaused)
            }
            if state != oldValue {
                cameraPreview?.checkAccess()
                onStateChange?(state)
            }
        }
    }
    private(set) var agents: [AgentSummary] = []
    private(set) var activity: [AuditEntry] = []
    @ObservationIgnored var isBlocked: @MainActor () -> Bool = { false }
    var openSignIns: [OpenSignIn] = []
    var shownSignIn: PendingAuthorization?
    var pendingAsk: CommandAsk? {
        didSet {
            publishStatus()
            guard pendingAsk?.id != oldValue?.id else { return }
            onAskChange?(pendingAsk)
            if let pendingAsk {
                onAskStart?(pendingAsk.id)
            }
        }
    }
    var shownAskId: String?
    var phoneAsk: AddPhoneAsk? {
        didSet { if phoneAsk != nil { cameraPreview?.cancel() } }
    }
    var redeemedSignIn: String?
    var unfinishedSignIn: String?
    var approvedSignIn: ApprovedSignIn?
    @ObservationIgnored var readyConnections = ReadyConnections()
    @ObservationIgnored var onSetupFinished: (@MainActor (SignInResult) -> Void)?
    @ObservationIgnored var onAgentReady: (@MainActor (_ id: String, _ name: String) -> Void)?
    var refusedByIos: Set<IosAbility> = []
    var biometry: Biometry? { biometric.findBiometry() }

    @ObservationIgnored let ownerStore: FileOwnerStore
    @ObservationIgnored let oauthStore: any OAuthStore
    @ObservationIgnored let audit: AuditLog
    @ObservationIgnored let biometric: any BiometricAsking
    @ObservationIgnored let clock: any Clock
    @ObservationIgnored let status: any StatusPublishing
    @ObservationIgnored var authority: AuthServer?
    @ObservationIgnored var onPauseChange: (@MainActor (Bool) -> Void)?
    @ObservationIgnored var onStateChange: (@MainActor (OwnerState) -> Void)?
    @ObservationIgnored var onAgentsChange: (@MainActor () -> Void)?
    @ObservationIgnored var onConnectionEnded: (@MainActor (ConnectionRef) -> Void)?
    @ObservationIgnored var onConnectionRemoved: (@MainActor (RemovedConnection) -> Void)?
    @ObservationIgnored var onSignedOut: (@MainActor (String) -> Void)?
    @ObservationIgnored var forgetSession: (@MainActor (String) -> Void)?
    @ObservationIgnored var onAskStart: (@MainActor (String) -> Void)?
    @ObservationIgnored var onAskChange: (@MainActor (CommandAsk?) -> Void)?
    @ObservationIgnored var pairing: PairingWindow?
    var setupPlace = SetupPlace.empty
    @ObservationIgnored var setupStore: VersionedFileStore<SetupPlace>? {
        didSet { loadSetup() }
    }
    @ObservationIgnored var healthPermission: any HealthPermitting = SystemHealthPermission()
    @ObservationIgnored var accessAsker = IosAccessAsker.buildDefault()
    @ObservationIgnored var onAbilitiesTurnedOn: (@MainActor (Set<IosAbility>) -> Void)?
    @ObservationIgnored var isTurningOnAbilities = false
    @ObservationIgnored var askWaiters: [String: CheckedContinuation<CommandAskAnswer, Never>] = [:]

    init(
        ownerStore: FileOwnerStore,
        oauthStore: any OAuthStore,
        audit: AuditLog,
        biometric: any BiometricAsking,
        clock: any Clock,
        status: any StatusPublishing
    ) {
        self.ownerStore = ownerStore
        self.oauthStore = oauthStore
        self.audit = audit
        self.biometric = biometric
        self.clock = clock
        self.status = status
        self.state = ownerStore.find()
        refresh()
    }

    func refresh() {
        state = ownerStore.find()
        refreshAgents()
        activity = ActivityEntries.listShown(audit.recent(limit: Self.recentActivityLimit))
        forgetSetupOnceAnswered()
    }

    func refreshAgents() {
        guard let authority else { return }
        let updated = authority.listConnections().compactMap { connection -> AgentSummary? in
            guard let access = state.findAgent(connection.id) else { return nil }
            let signIn = authority.agentSignIn(connection.id, isPaused: access.pause.isPaused)
            return AgentSummary.build(connection: connection, access: access, signIn: signIn)
        }
        .sorted { ($1.connectedAtMs, $0.id) < ($0.connectedAtMs, $1.id) }
        if updated != agents {
            agents = updated
            cameraPreview?.checkAccess()
            onAgentsChange?()
        }
    }

    private func publishStatus() {
        status.publish(StatusSnapshot(
            isPaused: state.pause.isPaused,
            requestExpiriesMs: pendingAsk.map { [$0.expiresAtMs] } ?? [],
            updatedAtMs: clock.nowMs()
        ))
    }

    func findAgent(_ id: String) -> AgentSummary? {
        agents.first { $0.id == id }
    }

    func findAgentName(actor: String) -> String? {
        agents.first { $0.id == actor }?.name
    }

    @discardableResult
    func apply(_ change: OwnerChange, reason: String) async -> OwnerProof {
        guard change.isChange else {
            return .proven
        }
        if change.needsBiometric {
            let outcome = await biometric.ask(reason: reason)
            guard outcome == .approved else {
                AppLog.record(.ownerChangeNotProven)
                return .notProven(outcome)
            }
        }
        guard !isBlocked() else { return .notProven(.failed) }
        guard ownerStore.find() == change.before else {
            AppLog.record(.ownerChangeNotProven)
            refresh()
            return .notProven(.failed)
        }
        guard ownerStore.save(change.after) else {
            AppLog.record(.ownerChangeNotSaved)
            refresh()
            return .notProven(.failed)
        }
        for note in change.notes {
            audit.record(actor: OwnerAuditAction.ownerActor, action: note.action.key, detail: note.detail, outcome: note.outcome)
        }
        refresh()
        return .proven
    }
}
