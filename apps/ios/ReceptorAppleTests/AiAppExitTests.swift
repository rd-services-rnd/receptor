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

    @Test(arguments: [NoticePermission.allowed, .refused, nil])
    func theReasonShowsOnlyBeforeIosHasAsked(permission: NoticePermission?) {
        #expect(NoticesHint.findLine(permission: permission, isMatchingNext: false, isLargeText: false) == nil)
        #expect(NoticesHint.findLine(permission: .notAsked, isMatchingNext: false, isLargeText: false) != nil)
    }

    @Test func withNotificationsOffTheNumberNeedsAReturnToReceptor() {
        let line = NoticesHint.findLine(permission: .refused, isMatchingNext: true, isLargeText: false)

        #expect(line == "When a number appears, come back to Receptor.")
    }

    @Test func largeTextGetsTheShorterReason() {
        let line = NoticesHint.findLine(permission: .notAsked, isMatchingNext: true, isLargeText: true)

        #expect(line == "Receptor can alert you to sign-ins and requests.")
    }
}
