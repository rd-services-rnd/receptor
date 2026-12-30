import Foundation
import ReceptorCore

struct SignInFacts: Equatable {
    let title: String
    let clientName: String
    let returnsTo: String?

    @MainActor
    init(_ pending: PendingAuthorization) {
        clientName = RequestText.toVisibleLine(pending.clientName)
        title = SignInTitle.build(clientName: clientName, deviceNoun: DeviceWord.noun)
        returnsTo = OAuthUriInput.parse(pending.redirectUri, recordInputFailure: AppLog.failureRecorder)
            .receiver.map(RequestText.toVisibleLine)
    }
}
