import Observation
import ReceptorCore

@MainActor
@Observable
final class PermissionRequestsModel {
    private(set) var openRequests: [PermissionRequest] = []
    var shownRequestId: String?

    @ObservationIgnored private let store: VersionedFileStore<PermissionRequestLog>
    @ObservationIgnored private let usable: UsableAbilities
    @ObservationIgnored private let owner: OwnerModel
    @ObservationIgnored private let removeNotice: @MainActor (String) -> Void

    init(
        store: VersionedFileStore<PermissionRequestLog>,
        usable: UsableAbilities,
        owner: OwnerModel,
        removeNotice: @escaping @MainActor (String) -> Void
    ) {
        self.store = store
        self.usable = usable
        self.owner = owner
        self.removeNotice = removeNotice
    }

    func refresh() async {
        await usable.refresh()
        removeMet()
    }

    func findRequest(_ id: String) -> PermissionRequest? {
        openRequests.first { $0.id == id }
    }

    func accept(_ request: PermissionRequest, abilities: [IosAbility]) async -> OwnerProof {
        guard let agent = owner.findAgent(request.connectionId), findRequest(request.id) != nil else {
            return .notProven(.failed)
        }
        let proof = await owner.shareRequested(abilities, with: agent)
        guard proof == .proven else {
            return proof
        }
        return answer(request, declined: request.abilities.filter { !abilities.contains($0) })
    }

    @discardableResult
    func decline(_ request: PermissionRequest) -> OwnerProof {
        answer(request, declined: request.abilities)
    }

    func forget(connectionId: String) {
        for request in openRequests where request.connectionId == connectionId {
            removeNotice(request.id)
        }
        if store.change({ log in (log.removing(connectionId: connectionId), ()) }) == nil {
            AppLog.record(.permissionRequestNotSaved)
        }
        removeMet()
    }

    private func answer(_ request: PermissionRequest, declined: [IosAbility]) -> OwnerProof {
        let nowMs = owner.clock.nowMs()
        let saved: Void? = store.change { log in (log.answering(requestId: request.id, declined: declined, atMs: nowMs), ()) }
        guard saved != nil else {
            AppLog.record(.permissionRequestNotSaved)
            return .notProven(.failed)
        }
        if !declined.isEmpty {
            owner.audit.record(
                actor: OwnerAuditAction.ownerActor,
                action: OwnerAuditAction.permsRequest.key,
                detail: owner.findAgent(request.connectionId)?.savedName ?? "",
                outcome: CommandAskAnswer.declined.auditOutcome
            )
            owner.refresh()
        }
        removeNotice(request.id)
        removeMet()
        return .proven
    }

    private func removeMet() {
        let nowMs = owner.clock.nowMs()
        let before = store.find().listOpen(nowMs: nowMs)
        let saved: Void? = store.change { log in (log.removingMet(nowMs: nowMs, canUse: usable.canUse), ()) }
        if saved == nil {
            AppLog.record(.permissionRequestNotSaved)
        }
        let open = store.find().listOpen(nowMs: nowMs)
        for request in before where !open.contains(request) {
            removeNotice(request.id)
        }
        openRequests = open.filter { owner.findAgent($0.connectionId) != nil }
    }
}
