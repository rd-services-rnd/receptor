import Testing
@testable import Receptor

@MainActor
struct NoticesHintTests {
    @Test func onlyRefusedNotificationsAskTheOwnerToCheckReceptor() {
        #expect(NoticesHint.findLine(permission: .refused) == "Check Receptor for requests.")
        for permission in [NoticePermission.allowed, .notAsked, nil] {
            #expect(NoticesHint.findLine(permission: permission) == nil)
        }
    }
}
