import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct ChangeFlowTests {
    private let store = FakeReminderStore(ChangeFixtures.reminder())

    private func prepare() throws -> PreparedChange<ChangeResult<ReminderItem>> {
        try ReminderChanges(store: store, time: ChangeFixtures.time).prepare(ChangeFixtures.call("reminders", "delete", "r1"))
    }

    @Test func anApprovedChangeIsWrittenOnceAndAskedWithItsPreview() async throws {
        let change = try prepare()
        var asked: [ChangePreview] = []
        let result = try await ChangeFlow.run(change) { asked.append($0); return nil } findRefusal: { nil }
        #expect(result == .deleted(id: "r1"))
        #expect(asked == [change.preview])
        #expect(store.state.writes == 1)
    }

    @Test(arguments: [RefusalReason.declined, .noAnswer])
    func nothingIsWrittenWithoutApproval(reason: RefusalReason) async throws {
        let failure = Reasons.fail(reason, "No.")
        await #expect(throws: failure) {
            try await ChangeFlow.run(try prepare()) { _ in failure } findRefusal: { nil }
        }
        #expect(store.state.writes == 0)
    }

    @Test func aPauseWhileAskingStopsAnApprovedChange() async throws {
        let paused = Reasons.fail(.paused, "Paused.")
        var isPaused = false
        await #expect(throws: paused) {
            try await ChangeFlow.run(try prepare()) { _ in isPaused = true; return nil } findRefusal: { isPaused ? paused : nil }
        }
        #expect(store.state.writes == 0)
    }

    @Test func preparingWritesNothing() throws {
        _ = try prepare()
        #expect(store.state.writes == 0)
        #expect(store.state.item == ChangeFixtures.reminder())
    }
}
