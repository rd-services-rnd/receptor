import ReceptorCore

@MainActor
struct AgentCleanup {
    let sessions: AgentSessions
    let healthOwners: FileHealthOwnerStore
    let agentLinks: AgentFileLinks
    let references: ActivityReferences
    let downloads: RunningDownloads
    let sharedFiles: SharedFilesModel
    let permissionRequests: PermissionRequestsModel
    let removeNotice: @MainActor (String) -> Void

    func watchConnections(of model: OwnerModel) {
        model.forgetSession = { [weak model] id in
            model?.cameraPreview?.end(for: id)
            sessions.forget(connectionId: id)
        }
        model.onSignedOut = { [weak model] connectionId in
            model?.cameraPreview?.end(for: connectionId)
            agentLinks.endAndRecord(connectionId: connectionId)
            stopDownloads(connectionId: connectionId)
        }
        model.onConnectionRemoved = { removed in
            agentLinks.endAndRecord(connectionId: removed.id, agentName: removed.name)
            stopDownloads(connectionId: removed.id)
            sharedFiles.forget(connectionId: removed.id)
            permissionRequests.forget(connectionId: removed.id)
            healthOwners.removeConnection(removed.id)
            references.forget(connectionId: removed.id)
            removeNotice(removed.id)
        }
    }

    func handleStateChange(_ state: OwnerState) {
        agentLinks.endAndRecordForPausedAgents(in: state)
        downloads.stop { !state.canServeDownload($0) }
    }

    private func stopDownloads(connectionId: String) {
        downloads.stop { $0.connectionId == connectionId }
    }
}
