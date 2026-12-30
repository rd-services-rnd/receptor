import Foundation
import ReceptorCore

struct SignInFacts: Equatable {
    let title: String
    let clientName: String
    let returnsTo: String?

    init(_ pending: PendingAuthorization) {
        title = RequestText.toVisibleLine(pending.addPhoneQuestion ?? "Connect \(pending.clientName)")
        clientName = RequestText.toVisibleLine(pending.clientName)
        returnsTo = OAuthUriInput.parse(pending.redirectUri, recordInputFailure: AppLog.failureRecorder)
            .receiver.map(RequestText.toVisibleLine)
    }
}
