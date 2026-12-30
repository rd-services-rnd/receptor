import Testing
@testable import Receptor

@MainActor
struct AiAppExitTests {
    @Test func iosAsksAboutNotificationsBeforeTheAiAppOpens() async {
        var steps: [String] = []
        let exit = AiAppExit {
            await Task.yield()
            steps.append("asked")
        }

        await exit.leave { steps.append("opened") }

        #expect(steps == ["asked", "opened"])
    }

    @Test func onlyRefusedNotificationsAskTheOwnerToCheckReceptor() {
        #expect(NoticesHint.findLine(permission: .refused) == "Check Receptor for requests.")
        for permission in [NoticePermission.allowed, .notAsked, nil] {
            #expect(NoticesHint.findLine(permission: permission) == nil)
        }
    }
}
