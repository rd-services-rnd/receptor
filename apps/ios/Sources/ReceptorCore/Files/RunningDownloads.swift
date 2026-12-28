import Foundation

public final class RunningDownloads: @unchecked Sendable {
    private struct Running {
        let link: FileLink
        let task: Task<Void, any Error>
    }

    private let lock = NSLock()
    private var running: [Int: Running] = [:]
    private var nextId = 0

    public init() {}

    public func stop(where isMatch: (FileLink) -> Bool) {
        let stopped = lock.withLock { running.values.filter { isMatch($0.link) } }
        for download in stopped {
            download.task.cancel()
        }
    }

    func run(_ link: FileLink, _ send: @escaping @Sendable () async throws -> Void) async throws {
        let (id, task) = start(link, send)
        defer { lock.withLock { running[id] = nil } }
        do {
            try await withTaskCancellationHandler {
                try await task.value
            } onCancel: {
                task.cancel()
            }
        } catch is CancellationError where !Task.isCancelled {
            throw GatewayReplyCutOff()
        }
    }

    private func start(_ link: FileLink, _ send: @escaping @Sendable () async throws -> Void) -> (Int, Task<Void, any Error>) {
        lock.withLock {
            let id = nextId
            nextId += 1
            let task = Task { try await send() }
            running[id] = Running(link: link, task: task)
            return (id, task)
        }
    }
}
