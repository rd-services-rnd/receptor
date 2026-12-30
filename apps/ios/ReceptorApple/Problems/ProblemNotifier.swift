import Foundation
import ReceptorCore
import UserNotifications

@MainActor
final class ProblemNotifier {
    private nonisolated static let millisecondsPerSecond: TimeInterval = 1000

    private let centre: any NoticeCentre
    private let clock: any Clock
    private var scheduled: [ProblemConcern: ProblemNotice] = [:]

    init(centre: any NoticeCentre = UNUserNotificationCenter.current(), clock: any Clock) {
        self.centre = centre
        self.clock = clock
    }

    func findPermission() async -> NoticePermission {
        await centre.findPermission()
    }

    func cancel(_ concerns: Set<ProblemConcern>) {
        guard !concerns.isEmpty else {
            return
        }
        concerns.forEach { scheduled[$0] = nil }
        centre.removePendingNotificationRequests(withIdentifiers: Self.toIds(concerns))
    }

    func clear(_ concerns: Set<ProblemConcern>) {
        guard !concerns.isEmpty else {
            return
        }
        centre.removeDeliveredNotifications(withIdentifiers: Self.toIds(concerns))
    }

    func schedule(_ notices: [ProblemNotice]) async -> [ProblemConcern: Int64] {
        await add(notices.filter { scheduled[$0.concern] != $0 })
        let held = notices.filter { scheduled[$0.concern] == $0 }
        return Dictionary(uniqueKeysWithValues: held.map { ($0.concern, $0.dueAtMs) })
    }

    private func add(_ changed: [ProblemNotice]) async {
        guard !changed.isEmpty, await centre.findPermission() == .allowed else {
            return
        }
        for notice in changed {
            do {
                try await centre.add(Self.buildRequest(notice, nowMs: clock.nowMs()))
                scheduled[notice.concern] = notice
            } catch {
                AppLog.record(.problemNoticeNotPosted)
            }
        }
    }

    private nonisolated static func buildRequest(_ notice: ProblemNotice, nowMs: Int64) -> UNNotificationRequest {
        let waitMs = max(ProblemTracker.shortestWaitMs, notice.dueAtMs - nowMs)
        return UNNotificationRequest(
            identifier: notice.id,
            content: UNMutableNotificationContent.build(
                title: notice.words.title,
                body: notice.words.text,
                threadId: ProblemNotice.threadId
            ),
            trigger: UNTimeIntervalNotificationTrigger(
                timeInterval: TimeInterval(waitMs) / millisecondsPerSecond,
                repeats: false
            )
        )
    }

    private static func toIds(_ concerns: Set<ProblemConcern>) -> [String] {
        concerns.map(ProblemNotice.toId).sorted()
    }
}
