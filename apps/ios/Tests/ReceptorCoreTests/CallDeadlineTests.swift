import Foundation
import ReceptorCore
import Synchronization
import Testing

struct CallDeadlineTests {
    private struct StoppedClock: Clock {
        let nowValueMs: Int64

        func nowMs() -> Int64 {
            nowValueMs
        }
    }

    private final class SteppingClock: Clock {
        private let valuesMs: Mutex<[Int64]>

        init(valuesMs: [Int64]) {
            self.valuesMs = Mutex(valuesMs)
        }

        func nowMs() -> Int64 {
            valuesMs.withLock { $0.count > 1 ? $0.removeFirst() : $0[0] }
        }
    }

    private struct Refused: Error {}

    private let deadline = CallDeadline(arrivedAtMs: 1_000)

    @Test func aCallEndsFiftyFiveSecondsAfterItArrives() {
        #expect(deadline.endsAtMs == 56_000)
        #expect(!deadline.isOver(nowMs: 55_999))
        #expect(deadline.isOver(nowMs: 56_000))
    }

    @Test func theOwnerIsAskedOnlyWithTwentySecondsLeft() {
        #expect(deadline.hasTimeToAnswer(nowMs: 36_000))
        #expect(!deadline.hasTimeToAnswer(nowMs: 36_001))
    }

    @Test func workThatEndsInTimeGivesItsValueOrItsError() async throws {
        let clock = StoppedClock(nowValueMs: 1_000)

        #expect(await deadline.findInTime(clock: clock) { 7 } == 7)
        await #expect(throws: Refused.self) {
            try await deadline.findInTime(clock: clock) { () async throws -> Int in throw Refused() }
        }
    }

    @Test func workThatNeverEndsIsLeftAtTheDeadline() async {
        let clock = StoppedClock(nowValueMs: 55_950)

        let started = ContinuousClock.now

        let answer = await deadline.findInTime(clock: clock) {
            await Task { try? await Task.sleep(for: .seconds(5)) }.value
            return 7
        }

        #expect(started.duration(to: .now) < .seconds(4))
        #expect(answer == nil)
    }

    @Test func aValueThatComesAfterTheDeadlineIsNotUsed() async {
        let clock = SteppingClock(valuesMs: [55_999, 55_999, 56_000])
        #expect(await deadline.findInTime(clock: clock) { 7 } == nil)
    }

    @Test func workIsNotStartedOnceTheCallIsOver() async {
        let starts = Mutex(0)
        for _ in 0..<200 {
            let answer = await deadline.findInTime(clock: StoppedClock(nowValueMs: 56_000)) { starts.withLock { $0 += 1 } }
            #expect(answer == nil)
        }
        #expect(starts.withLock { $0 } == 0)
    }
}
