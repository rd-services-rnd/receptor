public struct AgentFileLinks: Sendable {
    private let links: FileLinks
    private let audit: AuditLog
    private let findAgentName: @Sendable (_ connectionId: String) -> String?

    public init(
        links: FileLinks,
        audit: AuditLog,
        findAgentName: @escaping @Sendable (_ connectionId: String) -> String?
    ) {
        self.links = links
        self.audit = audit
        self.findAgentName = findAgentName
    }

    public func endAndRecord(connectionId: String) {
        endAndRecord(connectionId: connectionId, agentName: findAgentName(connectionId))
    }

    public func endAndRecord(connectionId: String, agentName: String?) {
        guard links.endAll(connectionId: connectionId), let agentName else {
            return
        }
        audit.record(actor: OwnerAuditAction.systemActor, action: OwnerAuditAction.filesEnded.key, detail: agentName)
    }

    public func endAndRecordForPausedAgents(in state: OwnerState) {
        links.saveOwedEnds()
        for connectionId in links.listLiveConnectionIds().sorted() where state.isPaused(connectionId: connectionId) {
            endAndRecord(connectionId: connectionId)
        }
    }
}
