import Foundation
import ReceptorCore
import UIKit

@MainActor
final class BackgroundGrace {
    typealias Expiry = @MainActor @Sendable () -> Void
    typealias Begin = @MainActor (@escaping Expiry) -> UIBackgroundTaskIdentifier

    private let budgetMs: Int64
    private let start: Begin
    private let stop: @MainActor (UIBackgroundTaskIdentifier) -> Void
    private let record: ConnectionRecorder?
    private var taskId: UIBackgroundTaskIdentifier = .invalid
    private var ending: Task<Void, Never>?
    private var generation = 0
    private(set) var expired = false

    init(
        budgetMs: Int64,
        record: ConnectionRecorder? = nil,
        start: @escaping Begin = { expire in
            UIApplication.shared.beginBackgroundTask(withName: StorageNames.backgroundGraceName) {
                MainActor.assumeIsolated { expire() }
            }
        },
        stop: @escaping @MainActor (UIBackgroundTaskIdentifier) -> Void = { UIApplication.shared.endBackgroundTask($0) }
    ) {
        self.budgetMs = budgetMs
        self.record = record
        self.start = start
        self.stop = stop
    }

    func begin(onExpiry: @escaping Expiry) {
        end()
        let deadline = ContinuousClock.now + .milliseconds(budgetMs)
        expired = false
        let expire: Expiry = { [weak self, generation] in
            guard let self, self.generation == generation else { return }
            self.expired = true
            onExpiry()
            if self.generation == generation { self.end() }
        }
        taskId = start(expire)
        if taskId == .invalid {
            AppLog.record(.backgroundGraceRefused)
            record?(.backgroundTask(state: .refused))
        } else {
            record?(.backgroundTask(state: .started))
        }
        if expired {
            end()
            return
        }
        ending = Task {
            do {
                try await Task.sleep(until: deadline, clock: .continuous)
            } catch {
                AppLog.record(.backgroundGraceCancelled)
                return
            }
            expire()
        }
    }

    func end() {
        generation += 1
        ending?.cancel()
        ending = nil
        guard taskId != .invalid else { return }
        let ended = taskId
        taskId = .invalid
        record?(.backgroundTask(state: .ended))
        stop(ended)
    }
}
