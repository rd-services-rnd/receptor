import Foundation
import Testing
import ReceptorCore

struct StatusSnapshotTests {
    private static let dayMs: Int64 = 86_400_000
    private static let melbourneMidnightMs: Int64 = 50_400_000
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

    @Test func theWidgetChangesWhenEachRequestExpiresAtMidnightAndWhenTheSnapshotGoesStale() throws {
        let snapshot = StatusSnapshot(
            isPaused: false,
            requestExpiriesMs: [updatedAtMs + 60_000, updatedAtMs - 1],
            updatedAtMs: updatedAtMs
        )

        #expect(snapshot.listChangeTimesMs(afterMs: updatedAtMs, zone: .gmt) == [
            updatedAtMs + 60_000,
            Self.dayMs,
            updatedAtMs + StatusSnapshot.staleAfterMs,
        ])
        #expect(snapshot.listChangeTimesMs(afterMs: Self.dayMs, zone: .gmt) == [updatedAtMs + StatusSnapshot.staleAfterMs])
        let melbourne = try #require(TimeZone(identifier: "Australia/Melbourne"))
        #expect(snapshot.listChangeTimesMs(afterMs: updatedAtMs, zone: melbourne).contains(Self.melbourneMidnightMs))
    }

    @Test func aSnapshotFromMidnightChangesOnceWhenItGoesStale() {
        let snapshot = StatusSnapshot(isPaused: false, requestExpiriesMs: [], updatedAtMs: Self.dayMs)

        #expect(snapshot.listChangeTimesMs(afterMs: Self.dayMs, zone: .gmt) == [2 * Self.dayMs])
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
