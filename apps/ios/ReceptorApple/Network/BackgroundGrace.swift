import Foundation
import UIKit

@MainActor
final class BackgroundGrace {
    private let budgetMs: Int64
    private var taskId: UIBackgroundTaskIdentifier = .invalid
    private var ending: Task<Void, Never>?

    init(budgetMs: Int64) {
        self.budgetMs = budgetMs
    }

    func begin(onExpiry: @escaping @Sendable () async -> Void) {
        end()
        taskId = UIApplication.shared.beginBackgroundTask(withName: StorageNames.backgroundGraceName) { [weak self] in
            Task { await onExpiry() }
            MainActor.assumeIsolated { self?.end() }
        }
        guard taskId != .invalid else {
            AppLog.record(.backgroundGraceRefused)
            return
        }
        ending = Task { [weak self, budgetMs] in
            do {
                try await Task.sleep(for: .milliseconds(budgetMs))
            } catch {
                AppLog.record(.backgroundGraceCancelled)
                return
            }
            self?.end()
        }
    }

    func end() {
        ending?.cancel()
        ending = nil
        guard taskId != .invalid else {
            return
        }
        UIApplication.shared.endBackgroundTask(taskId)
        taskId = .invalid
    }
}
