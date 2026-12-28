import ReceptorCore
import Testing
@testable import Receptor

struct CommandAskAnswerTests {
    @Test func approvedAnswersAreRecordedAsOk() {
        #expect(CommandAskAnswer.approved.auditOutcome == AuditLog.okOutcome)
    }

    @Test(arguments: [
        (CommandAskAnswer.declined, "Declined"),
        (.noAnswer, "No answer in time"),
    ])
    func refusedAnswersReadPlainlyInActivity(answer: CommandAskAnswer, note: String) {
        #expect(ActivityOutcome.toNote(answer.auditOutcome) == note)
    }
}
