import Foundation

public protocol CameraStage: Sendable {
    func open(_ shot: CameraShot) async throws(CameraStop)
    func show(secondsLeft: Int) async
    func findStop() async -> CameraStop?
    func takePhoto() async throws(CameraStop) -> Data
    func close(_ shot: CameraShot) async
}

public struct CameraShot: Sendable, Equatable {
    public static let countdownSeconds = 3
    static let checksPerSecond = 4
    static let msToTake: Int64 = 8_000

    public let id: String
    public let agentName: String
    public let lens: CameraLens

    public init(id: String, agentName: String, lens: CameraLens) {
        self.id = id
        self.agentName = RequestText.toVisibleLine(agentName)
        self.lens = lens
    }

    public func take(
        on stage: any CameraStage,
        deadline: CallDeadline,
        clock: any Clock,
        wait: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        findRefusal: @escaping @Sendable () -> CommandFailure?
    ) async throws -> Data {
        let result: Result<Data, any Error>
        do {
            guard let photo = try await deadline.findInTime(clock: clock, work: {
                try await countDownAndTake(on: stage, wait: wait, findRefusal: findRefusal)
            }) else {
                throw CallDeadline.buildOver()
            }
            result = .success(photo)
        } catch let stop as CameraStop {
            result = .failure(stop.buildFailure())
        } catch {
            result = .failure(error)
        }
        await stage.close(self)
        return try result.get()
    }

    private func countDownAndTake(
        on stage: any CameraStage,
        wait: @Sendable (Duration) async throws -> Void,
        findRefusal: @Sendable () -> CommandFailure?
    ) async throws -> Data {
        if let failure = findRefusal() {
            throw failure
        }
        try await stage.open(self)
        for secondsLeft in stride(from: Self.countdownSeconds, to: 0, by: -1) {
            await stage.show(secondsLeft: secondsLeft)
            for _ in 0..<Self.checksPerSecond {
                try await wait(.seconds(1) / Self.checksPerSecond)
                try await requireAllowed(stage, findRefusal: findRefusal)
            }
        }
        let photo = try await stage.takePhoto()
        try await requireAllowed(stage, findRefusal: findRefusal)
        return photo
    }

    private func requireAllowed(_ stage: any CameraStage, findRefusal: @Sendable () -> CommandFailure?) async throws {
        try Task.checkCancellation()
        if let stop = await stage.findStop() {
            throw stop
        }
        if let failure = findRefusal() {
            throw failure
        }
    }
}
