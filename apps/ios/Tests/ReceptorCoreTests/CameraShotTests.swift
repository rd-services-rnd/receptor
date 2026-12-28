import Foundation
import Synchronization
import Testing
@testable import ReceptorCore
import ReceptorProtocol

struct CameraShotTests {
    private static let startMs: Int64 = 1_000_000
    private static let photo = Data("photo".utf8)
    private static let shot = CameraShot(id: "s1", agentName: "Claude", lens: .back)
    private static let paused = Reasons.fail(.paused, "Paused.")

    private static func take(_ stage: FakeStage, findRefusal: @escaping @Sendable () -> CommandFailure? = { nil }) async throws -> Data {
        try await shot.take(
            on: stage,
            deadline: CallDeadline(arrivedAtMs: startMs),
            clock: StillClock(ms: startMs),
            wait: { stage.waited($0) },
            findRefusal: findRefusal
        )
    }

    @Test func aPhotoIsTakenAfterThreeCountedSecondsAndTheCameraCloses() async throws {
        let stage = FakeStage(photo: .success(Self.photo))

        #expect(try await Self.take(stage) == Self.photo)

        #expect(stage.steps == ["open back", "3", "2", "1", "photo", "close"])
        #expect(stage.waitedTotal == .seconds(3))
    }

    @Test(arguments: [
        (CameraStop.cancelled, RefusalReason.declined), (.leftApp, .declined), (.unavailable, .unavailable),
    ])
    func stoppingDuringTheCountdownTakesNothing(stop: CameraStop, reason: RefusalReason) async throws {
        let stage = FakeStage(photo: .success(Self.photo), stop: stop, stopsAtCheck: 5)

        let failure = await #expect(throws: CommandFailure.self) { try await Self.take(stage) }

        #expect(failure?.refusal == reason)
        #expect(stage.steps == ["open back", "3", "2", "close"])
    }

    @Test func aStopWhileThePhotoIsTakenThrowsThePhotoAway() async throws {
        let stage = FakeStage(photo: .success(Self.photo), stop: .cancelled, stopsAtCheck: 13)

        await #expect(throws: CameraStop.cancelled.buildFailure()) { try await Self.take(stage) }

        #expect(stage.steps.suffix(2) == ["photo", "close"])
    }

    @Test(arguments: [1, 6, 14])
    func pausingOrRevokingStopsTheShotAtAnyPoint(refusedAtCheck: Int) async throws {
        let stage = FakeStage(photo: .success(Self.photo))
        let checks = Mutex(0)

        await #expect(throws: Self.paused) {
            try await Self.take(stage) {
                checks.withLock { count in
                    count += 1
                    return count >= refusedAtCheck ? Self.paused : nil
                }
            }
        }

        #expect(stage.steps.last == "close")
        #expect(stage.steps.contains("photo") == (refusedAtCheck == 14))
    }

    @Test func aCameraThatWillNotOpenOrTakeAPhotoFails() async throws {
        let closed = FakeStage(photo: .success(Self.photo), openFailure: .inUse)
        let broken = FakeStage(photo: .failure(.unavailable))

        await #expect(throws: CameraStop.inUse.buildFailure()) { try await Self.take(closed) }
        await #expect(throws: CameraStop.unavailable.buildFailure()) { try await Self.take(broken) }

        #expect(closed.steps == ["close"])
    }

    @Test func aCallThatHasEndedOpensNoCamera() async throws {
        let stage = FakeStage(photo: .success(Self.photo))
        let failure = await #expect(throws: CommandFailure.self) {
            try await Self.shot.take(
                on: stage,
                deadline: CallDeadline(arrivedAtMs: Self.startMs - CallDeadline.callMs),
                clock: StillClock(ms: Self.startMs),
                findRefusal: { nil }
            )
        }
        #expect(failure == CallDeadline.buildOver())
        #expect(stage.steps == ["close"])
    }

    @Test func aHiddenCharacterInTheAgentsNameIsShown() {
        #expect(CameraShot(id: "s", agentName: "Clau\u{200B}de", lens: .front).agentName == "Clau⟨U+200B⟩de")
    }
}

private struct StillClock: Clock {
    let ms: Int64

    func nowMs() -> Int64 {
        ms
    }
}

private final class FakeStage: CameraStage {
    private struct Record {
        var steps: [String] = []
        var waited: Duration = .zero
        var checks = 0
    }

    private let record = Mutex(Record())
    private let photo: Result<Data, CameraStop>
    private let stop: CameraStop?
    private let stopsAtCheck: Int
    private let openFailure: CameraStop?

    init(photo: Result<Data, CameraStop>, stop: CameraStop? = nil, stopsAtCheck: Int = 0, openFailure: CameraStop? = nil) {
        self.photo = photo
        self.stop = stop
        self.stopsAtCheck = stopsAtCheck
        self.openFailure = openFailure
    }

    var steps: [String] {
        record.withLock { $0.steps }
    }

    var waitedTotal: Duration {
        record.withLock { $0.waited }
    }

    func waited(_ duration: Duration) {
        record.withLock { $0.waited += duration }
    }

    func open(_ shot: CameraShot) async throws(CameraStop) {
        if let openFailure {
            throw openFailure
        }
        add("open \(shot.lens.key)")
    }

    func show(secondsLeft: Int) async {
        add("\(secondsLeft)")
    }

    func findStop() async -> CameraStop? {
        record.withLock { record in
            record.checks += 1
            return record.checks >= stopsAtCheck ? stop : nil
        }
    }

    func takePhoto() async throws(CameraStop) -> Data {
        add("photo")
        return try photo.get()
    }

    func close(_ shot: CameraShot) async {
        add("close")
    }

    private func add(_ step: String) {
        record.withLock { $0.steps.append(step) }
    }
}
