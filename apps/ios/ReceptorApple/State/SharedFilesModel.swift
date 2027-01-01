import Foundation
import Observation
import ReceptorCore

@MainActor
@Observable
final class SharedFilesModel {
    private(set) var items: [SharedItem] = []
    private(set) var openRequests: [FileRequest] = []
    var shownRequestId: String?

    @ObservationIgnored private let shared: SharedFiles
    @ObservationIgnored private let owner: OwnerModel
    @ObservationIgnored private let ids: Ids
    @ObservationIgnored private let removeNotice: @MainActor (String) -> Void

    init(shared: SharedFiles, owner: OwnerModel, ids: Ids, removeNotice: @escaping @MainActor (String) -> Void) {
        self.shared = shared
        self.owner = owner
        self.ids = ids
        self.removeNotice = removeNotice
        refresh()
    }

    func refresh() {
        let state = shared.store.find()
        items = state.items
        openRequests = state.listOpenRequests(nowMs: owner.clock.nowMs()).filter { owner.findAgent($0.connectionId) != nil }
    }

    func findRequest(_ id: String) -> FileRequest? {
        openRequests.first { $0.id == id }
    }

    func findItem(_ id: String) -> SharedItem? {
        items.first { $0.id == id }
    }

    func listItems(connectionId: String) -> [SharedItem] {
        items.filter { $0.isShared(with: connectionId) }
    }

    func pick(_ url: URL) -> PickedItem? {
        shared.pick(url)
    }

    func share(_ picked: PickedItem, for request: FileRequest) async -> OwnerProof {
        guard let agent = owner.findAgent(request.connectionId) else {
            return .notProven(.failed)
        }
        let outcome = await owner.biometric.ask(reason: OwnerReasons.share(itemNamed: ShownText.clean(picked.name), with: agent.name))
        guard outcome == .approved else {
            return .notProven(outcome)
        }
        guard !owner.isBlocked() else { return .notProven(.failed) }
        let nowMs = owner.clock.nowMs()
        let itemId = ids.short()
        let shownItem = shared.store.change { state -> (next: SharedFilesState, answer: SharedItem?) in
            guard state.listOpenRequests(nowMs: nowMs).contains(where: { $0.id == request.id }) else {
                return (state, nil)
            }
            let next = state.sharing(picked, id: itemId, forRequest: request, atMs: nowMs)
            return (next, Self.findSaved(picked, id: itemId, in: next))
        }
        guard let item = shownItem ?? nil else {
            return finishUnsaved()
        }
        record(.filesShareOn, item: item, scope: agent.savedName)
        removeNotice(request.id)
        refresh()
        return .proven
    }

    func decline(_ request: FileRequest) {
        let nowMs = owner.clock.nowMs()
        guard shared.store.change({ state in (state.declining(requestId: request.id, atMs: nowMs), ()) }) != nil else {
            _ = finishUnsaved()
            return
        }
        owner.audit.record(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.filesRequest.key,
            detail: owner.findAgent(request.connectionId)?.savedName ?? "",
            outcome: CommandAskAnswer.declined.auditOutcome
        )
        owner.refresh()
        removeNotice(request.id)
        refresh()
    }

    @discardableResult
    func add(_ picked: PickedItem) -> SharedItem? {
        let itemId = ids.short()
        let added = shared.store.change { state -> (next: SharedFilesState, answer: SharedItem?) in
            let next = state.sharing(picked, id: itemId, connectionIds: [])
            return (next, Self.findSaved(picked, id: itemId, in: next))
        }
        guard let item = added ?? nil else {
            _ = finishUnsaved()
            return nil
        }
        if item.id == itemId {
            record(.filesShareOn, item: item, scope: ActivityLine.deviceScope)
        }
        refresh()
        return item
    }

    func setShared(_ item: SharedItem, with agent: AgentSummary, isShared: Bool) async -> OwnerProof {
        if isShared {
            let outcome = await owner.biometric.ask(reason: OwnerReasons.share(itemNamed: item.name, with: agent.name))
            guard outcome == .approved else {
                return .notProven(outcome)
            }
        }
        guard owner.findAgent(agent.id) != nil else {
            return .notProven(.failed)
        }
        return save(connectionId: agent.id, agentName: agent.savedName) {
            $0.setting(itemId: item.id, connectionId: agent.id, isShared: isShared)
        }
    }

    @discardableResult
    func chooseAtSignIn(itemIds: Set<String>, connectionId: String, agentName: String) -> OwnerProof {
        save(connectionId: connectionId, agentName: agentName) {
            $0.choosing(itemIds: itemIds, connectionId: connectionId)
        }
    }

    func remove(_ item: SharedItem) -> OwnerProof {
        guard shared.store.change({ state in (state.removing(itemId: item.id), ()) }) != nil else {
            return finishUnsaved()
        }
        record(.filesShareOff, item: item, scope: ActivityLine.deviceScope)
        refresh()
        return .proven
    }

    func forget(connectionId: String) {
        for request in openRequests where request.connectionId == connectionId {
            removeNotice(request.id)
        }
        if shared.store.change({ state in (state.removing(connectionId: connectionId), ()) }) == nil {
            AppLog.record(.sharedFilesNotSaved)
        }
        refresh()
    }

    private func save(
        connectionId: String,
        agentName: String,
        change: (SharedFilesState) -> SharedFilesState
    ) -> OwnerProof {
        let saved = shared.store.change { state in
            let next = change(state)
            return (next, (before: state.listItems(connectionId: connectionId), after: next.listItems(connectionId: connectionId)))
        }
        guard let saved else {
            return finishUnsaved()
        }
        for item in saved.before where !saved.after.contains(where: { $0.id == item.id }) {
            record(.filesShareOff, item: item, scope: agentName)
        }
        for item in saved.after where !saved.before.contains(where: { $0.id == item.id }) {
            record(.filesShareOn, item: item, scope: agentName)
        }
        refresh()
        return .proven
    }

    private static func findSaved(_ picked: PickedItem, id: String, in state: SharedFilesState) -> SharedItem? {
        state.findItem(id: id) ?? picked.knownItemId.flatMap(state.findItem(id:))
    }

    private func finishUnsaved() -> OwnerProof {
        AppLog.record(.sharedFilesNotSaved)
        refresh()
        return .notProven(.failed)
    }

    private func record(_ action: OwnerAuditAction, item: SharedItem, scope: String) {
        owner.audit.record(actor: OwnerAuditAction.ownerActor, action: action.key, detail: item.buildAuditDetail(scope: scope))
        owner.refresh()
    }
}
