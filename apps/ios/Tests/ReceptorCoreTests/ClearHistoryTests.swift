import Synchronization
import Testing
@testable import ConnectionDiagnostics
import ReceptorCore

struct ClearHistoryTests {
    @Test(arguments: [true, false])
    func onlyOwnerApprovalClearsHistory(approved: Bool) async {
        let event = ConnectionEvent(atMs: SystemClock().nowMs(), event: .processStarted(lastStop: .unknown))
        let stored = Mutex([event])
        let writes = Mutex(0)
        let reasons = Mutex<[String]>([])
        let journal = ConnectionJournal(
            clock: SystemClock(),
            load: { stored.withLock { $0 } },
            append: { _ in false },
            save: { entries in
                writes.withLock { $0 += 1 }
                stored.withLock { $0 = entries }
                return true
            }
        )
        #expect(DiagnosticsText.clear == "Clear history")
        #expect(await journal.snapshot() == [event])
        let result = await ClearHistory.run(journal: journal) { reason in
            reasons.withLock { $0.append(reason) }
            return approved
        }
        #expect(reasons.withLock { $0 } == ["Connection history"])
        #expect(result == (approved ? .cleared : .notApproved))
        #expect(ClearHistory.notice(result) == (approved ? "History cleared." : nil))
        #expect(writes.withLock { $0 } == (approved ? 1 : 0))
        let expected = approved ? [] : [event]
        #expect(stored.withLock { $0 } == expected)
        #expect(await journal.snapshot() == expected)
    }
}
