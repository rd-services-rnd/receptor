import Foundation
import ReceptorCore
import UIKit

@MainActor
final class BackgroundGrace {
    typealias Expiry = @MainActor @Sendable () -> Void
    typealias Begin = @MainActor (@escaping Expiry) -> UIBackgroundTaskIdentifier

    static let endMarginMs: Int64 = 1_000

    private let budgetMs: Int64?
    private let endMarginMs: Int64
    private let findTimeLeftMs: @MainActor () -> Int64?
    private let start: Begin
    private let stop: @MainActor (UIBackgroundTaskIdentifier) -> Void
    private let record: ConnectionRecorder?
    private var taskId: UIBackgroundTaskIdentifier = .invalid
    private var ending: Task<Void, Never>?
    private var generation = 0
    private var endsAt: ContinuousClock.Instant?
    private(set) var expired = false

    var isHolding: Bool { taskId != .invalid && !expired }
    var timeLeftMs: Int64 { isHolding ? max(0, endsAt.map { -$0.elapsedMs } ?? 0) : 0 }

    init(
        budgetMs: Int64? = nil,
        endMarginMs: Int64 = BackgroundGrace.endMarginMs,
        record: ConnectionRecorder? = nil,
        findTimeLeftMs: @escaping @MainActor () -> Int64? = BackgroundGrace.findTimeLeftMs,
        start: @escaping Begin = { expire in
            UIApplication.shared.beginBackgroundTask(withName: StorageNames.backgroundGraceName) {
                MainActor.assumeIsolated { expire() }
            }
        },
        stop: @escaping @MainActor (UIBackgroundTaskIdentifier) -> Void = { UIApplication.shared.endBackgroundTask($0) }
    ) {
        self.budgetMs = budgetMs
        self.endMarginMs = endMarginMs
        self.record = record
        self.findTimeLeftMs = findTimeLeftMs
        self.start = start
        self.stop = stop
    }

    @discardableResult
    func begin(onExpiry: @escaping Expiry) -> Int64 {
        end()
        let startedAt = ContinuousClock.now
        expired = false
        let expire: Expiry = { [weak self, generation] in
            guard let self, self.generation == generation else { return }
            self.expired = true
            onExpiry()
            if self.generation == generation { self.end() }
        }
        taskId = start(expire)
        let timeLeftMs = findTimeLeftMs()
        if taskId == .invalid {
            AppLog.record(.backgroundGraceRefused)
            record?(.backgroundTask(state: .refused, remainingMs: timeLeftMs))
        } else {
            record?(.backgroundTask(state: .started, remainingMs: timeLeftMs))
        }
        if expired {
            end()
            return 0
        }
        let stayMs = budgetMs ?? timeLeftMs ?? PushWake.wakeBudgetMs
        endsAt = startedAt + .milliseconds(stayMs)
        let deadline = startedAt + .milliseconds(budgetMs ?? max(0, stayMs - endMarginMs))
        ending = Task {
            do {
                try await Task.sleep(until: deadline, clock: .continuous)
            } catch {
                AppLog.record(.backgroundGraceCancelled)
                return
            }
            expire()
        }
        return stayMs
    }

    func end() {
        generation += 1
        ending?.cancel()
        ending = nil
        guard taskId != .invalid else { return }
        let ended = taskId
        taskId = .invalid
        record?(.backgroundTask(state: .ended, remainingMs: findTimeLeftMs()))
        stop(ended)
    }

    private static func findTimeLeftMs() -> Int64? {
        let seconds = UIApplication.shared.backgroundTimeRemaining
        return seconds < .greatestFiniteMagnitude ? Int64(seconds * 1_000) : nil
    }
}
