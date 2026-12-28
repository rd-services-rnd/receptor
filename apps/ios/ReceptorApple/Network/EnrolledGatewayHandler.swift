import Foundation
import ReceptorCore

struct EnrolledGatewayHandler: GatewayRequestHandler {
    static let notEnrolledStatus = 503

    let store: KeychainEnrolmentStore
    let gatewayBase: String
    let router: PhoneHttpRouter
    let dashboard: PhoneHttpDashboardRoutes
    let sessions: AgentSessions
    let fileLinks: FileLinkAnswers
    let uploads: UploadAnswers

    func handle(request: GatewayInput.Request, phone: EnrolledPhone, exchange: GatewayExchange) async throws {
        guard await store.findEnrolment() != nil else {
            AppLog.record(.gatewayRequestBeforeEnrolment)
            try await exchange.respond(.empty(status: Self.notEnrolledStatus))
            return
        }
        let handler = PhoneHttpGatewayHandler(
            router: router,
            base: gatewayBase,
            dashboard: dashboard,
            sessions: sessions,
            fileLinks: fileLinks,
            uploads: uploads
        )
        try await handler.handle(request: request, phone: phone, exchange: exchange)
    }
}
