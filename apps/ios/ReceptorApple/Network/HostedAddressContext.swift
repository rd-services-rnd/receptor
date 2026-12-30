import Foundation
import ReceptorCore

struct HostedAddressContext: Sendable {
    let store: KeychainEnrolmentStore
    let handler: EnrolledGatewayHandler
    let endpoint: RelayEndpoint
    let recordUsageLimit: @Sendable (GatewayUsageLimit) async -> Void
    let markConnectionReady: @Sendable (ConnectionRef) -> Void

    @MainActor
    static func build(
        folder: StorageFolder,
        router: PhoneHttpRouter,
        model: OwnerModel,
        audit: AuditLog,
        sessions: AgentSessions,
        endpoint: RelayEndpoint,
        fileLinks: FileLinkAnswers,
        uploads: UploadAnswers,
        recordUsageLimit: @escaping @Sendable (GatewayUsageLimit) async -> Void
    ) -> HostedAddressContext {
        let store = KeychainEnrolmentStore(folder: folder)
        let dashboard = PhoneHttpDashboardRoutes(
            readActivityPage: { request in audit.readActivityPage(request) },
            narrowings: RemoteNarrowings(
                key: endpoint.key,
                seqStore: FileRemoteSeqStore(folder: folder),
                apply: { narrowing in await model.applyRemote(narrowing) },
                recordFailure: AppLog.failureRecorder
            ),
            recordInputFailure: AppLog.failureRecorder
        )
        return HostedAddressContext(
            store: store,
            handler: EnrolledGatewayHandler(
                store: store,
                gatewayBase: endpoint.gatewayBase,
                router: router,
                dashboard: dashboard,
                sessions: sessions,
                fileLinks: fileLinks,
                uploads: uploads
            ),
            endpoint: endpoint,
            recordUsageLimit: recordUsageLimit,
            markConnectionReady: { ref in Task { @MainActor in model.markConnectionReady(ref) } }
        )
    }
}
