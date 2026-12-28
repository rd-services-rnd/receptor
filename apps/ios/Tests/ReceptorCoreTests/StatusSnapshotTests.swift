import Foundation
import Testing
import ReceptorCore

struct StatusSnapshotTests {
    private let updatedAtMs: Int64 = 1_000_000

    @Test func aMissingSnapshotReadsAsUnknown() {
        #expect(StatusGlance.build(nil, atMs: updatedAtMs) == .unknown)
    }

    @Test func aSnapshotOlderThanADayReadsAsUnknown() {
        let snapshot = StatusSnapshot(isPaused: false, requestExpiriesMs: [], updatedAtMs: updatedAtMs)

        #expect(StatusGlance.build(snapshot, atMs: updatedAtMs + StatusSnapshot.staleAfterMs - 1) != .unknown)
        #expect(StatusGlance.build(snapshot, atMs: updatedAtMs + StatusSnapshot.staleAfterMs) == .unknown)
    }

    @Test func onlyRequestsThatHaveNotExpiredAreCounted() {
        let snapshot = StatusSnapshot(
            isPaused: false,
            requestExpiriesMs: [updatedAtMs + 60_000, updatedAtMs + 30_000],
            updatedAtMs: updatedAtMs
        )

        #expect(StatusGlance.build(snapshot, atMs: updatedAtMs) == .on(updatedAtMs: updatedAtMs, waitingRequests: 2))
        #expect(StatusGlance.build(snapshot, atMs: updatedAtMs + 30_000) == .on(updatedAtMs: updatedAtMs, waitingRequests: 1))
        #expect(StatusGlance.build(snapshot, atMs: updatedAtMs + 60_000) == .on(updatedAtMs: updatedAtMs, waitingRequests: 0))
    }

    @Test func aPausedPhoneShowsNoWaitingRequests() {
        let snapshot = StatusSnapshot(isPaused: true, requestExpiriesMs: [updatedAtMs + 60_000], updatedAtMs: updatedAtMs)

        #expect(StatusGlance.build(snapshot, atMs: updatedAtMs) == .paused(updatedAtMs: updatedAtMs))
        #expect(snapshot.countWaitingRequests(atMs: updatedAtMs) == 0)
    }

    @Test func theWidgetChangesWhenEachRequestExpiresAndWhenTheSnapshotGoesStale() {
        let snapshot = StatusSnapshot(
            isPaused: false,
            requestExpiriesMs: [updatedAtMs + 60_000, updatedAtMs - 1],
            updatedAtMs: updatedAtMs
        )

        #expect(snapshot.listChangeTimesMs(afterMs: updatedAtMs) == [
            updatedAtMs + 60_000,
            updatedAtMs + StatusSnapshot.staleAfterMs,
        ])
    }

    @Test func aSnapshotReplacesTheLastOneOnlyWhenTheStatusChangesOrAnHourHasPassed() {
        let last = StatusSnapshot(isPaused: false, requestExpiriesMs: [], updatedAtMs: updatedAtMs)
        let sameSoon = StatusSnapshot(isPaused: false, requestExpiriesMs: [], updatedAtMs: updatedAtMs + 1_000)
        let sameLater = StatusSnapshot(
            isPaused: false,
            requestExpiriesMs: [],
            updatedAtMs: updatedAtMs + StatusSnapshot.refreshAfterMs
        )
        let paused = StatusSnapshot(isPaused: true, requestExpiriesMs: [], updatedAtMs: updatedAtMs + 1_000)
        let waiting = StatusSnapshot(isPaused: false, requestExpiriesMs: [updatedAtMs + 60_000], updatedAtMs: updatedAtMs + 1_000)

        #expect(sameSoon.shouldReplace(nil))
        #expect(!sameSoon.shouldReplace(last))
        #expect(sameLater.shouldReplace(last))
        #expect(paused.shouldReplace(last))
        #expect(waiting.shouldReplace(last))
    }

    @Test func aBuiltSnapshotReadsBack() throws {
        let snapshot = StatusSnapshot(isPaused: true, requestExpiriesMs: [3, 1], updatedAtMs: updatedAtMs)

        let read = try StatusSnapshot.parse(snapshot.build())

        #expect(read == snapshot)
        #expect(read.requestExpiriesMs == [1, 3])
    }
}
