import Foundation
import ReceptorCore

struct SignInFacts: Equatable {
    let title: String
    let clientName: String
    let phoneName: String?
    let returnsTo: String?

    init(_ pending: PendingAuthorization) {
        title = RequestText.toVisibleLine(pending.addPhoneQuestion ?? "Connect \(pending.clientName)")
        clientName = RequestText.toVisibleLine(pending.clientName)
        phoneName = pending.phoneName.map(RequestText.toVisibleLine)
        returnsTo = OAuthUriInput.parse(pending.redirectUri, recordInputFailure: AppLog.failureRecorder)
            .receiver.map(RequestText.toVisibleLine)
    }
}
