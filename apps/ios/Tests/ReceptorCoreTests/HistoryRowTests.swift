import Testing
@testable import ReceptorCore

struct HistoryRowTests {
    private let event = ConnectionEvent(atMs: 1, event: .networkChanged(network: .wifi, isWorking: true))

    @Test func aNewEventLeavesEveryOtherRowWithItsOwnId() {
        var history = ConnectionHistory()
        history.update([event, event], nowMs: 1)
        let before = history.rows
        let isKept = history.append(event, nowMs: 1)
        #expect(isKept)
        #expect(Array(history.rows.dropLast()) == before)
        #expect(Set(history.rows.map(\.id)).count == 3)
    }

    @Test func droppingTheOldestEventsKeepsTheIdsOfTheRest() {
        var history = ConnectionHistory()
        history.update(Array(repeating: event, count: ConnectionHistory.limit), nowMs: 1)
        let before = history.rows
        let isKept = history.append(event, nowMs: 1)
        #expect(isKept)
        #expect(history.rows.count < before.count)
        #expect(Array(history.rows.dropLast()) == Array(before.suffix(history.rows.count - 1)))
    }

    @Test func clearingNeverGivesAnOldIdToALaterEvent() {
        var history = ConnectionHistory()
        history.update([event], nowMs: 1)
        let old = history.rows.map(\.id)
        history.clear()
        #expect(history.rows.isEmpty)
        let isKept = history.append(event, nowMs: 1)
        #expect(isKept)
        #expect(!old.contains(history.rows[0].id))
    }
}
