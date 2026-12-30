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

    @Test(arguments: [NoticesMoment.matching, .asking("Claude")])
    func theReasonShowsOnlyBeforeIosHasAsked(moment: NoticesMoment) {
        #expect(NoticesHint.findLine(permission: .allowed, moment: moment, isLargeText: false) == nil)
        #expect(NoticesHint.findLine(permission: nil, moment: moment, isLargeText: false) == nil)
        #expect(NoticesHint.findLine(permission: .notAsked, moment: moment, isLargeText: false) != nil)
    }

    @Test func aFirstQuestionSaysWhatTheAlertsAreFor() {
        #expect(NoticesHint.findLine(permission: .notAsked, moment: .asking("Claude"), isLargeText: false)
            == "Get alerts when Claude asks for access.")
        #expect(NoticesHint.findLine(permission: .refused, moment: .asking("Claude"), isLargeText: false)
            == "Open Receptor to check for requests.")
    }

    @Test func withNotificationsOffTheNumberNeedsAReturnToReceptor() {
        let line = NoticesHint.findLine(permission: .refused, moment: .matching, isLargeText: false)

        #expect(line == "When a number appears, come back to Receptor.")
    }

    @Test func largeTextGetsTheShorterReason() {
        let line = NoticesHint.findLine(permission: .notAsked, moment: .matching, isLargeText: true)

        #expect(line == "Receptor can alert you to sign-ins and requests.")
    }
}
