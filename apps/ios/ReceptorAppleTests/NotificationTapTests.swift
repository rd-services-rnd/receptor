import Foundation
import ObjectiveC
import Testing
import UIKit
import UserNotifications
@testable import Receptor

@MainActor
struct NotificationTapTests {
    @MainActor
    private final class Calls {
        var steps: [String] = []
        var threadsAreMain: [Bool] = []
    }

    private struct NotBuilt: Error {}

    private let calls = Calls()
    private let notifier = RequestNotifier()

    private func buildNotification(threadId: String, isPassive: Bool = false) throws -> UNNotification {
        let content = UNMutableNotificationContent()
        content.threadIdentifier = threadId
        content.interruptionLevel = isPassive ? .passive : .active
        let notification = try #require(class_createInstance(UNNotification.self, 0) as? UNNotification)
        notification.setValue(UNNotificationRequest(identifier: "r1", content: content, trigger: nil), forKey: "request")
        return notification
    }

    private func buildTap(threadId: String) throws -> UNNotificationResponse {
        let response = try #require(class_createInstance(UNNotificationResponse.self, 0) as? UNNotificationResponse)
        response.setValue(try buildNotification(threadId: threadId), forKey: "notification")
        response.setValue(UNNotificationDefaultActionIdentifier, forKey: "actionIdentifier")
        return response
    }

    nonisolated private func recordFinish(_ step: String) {
        let isMain = Thread.isMainThread
        DispatchQueue.main.async {
            MainActor.assumeIsolated {
                calls.steps.append(step)
                calls.threadsAreMain.append(isMain)
            }
        }
    }

    private func waitForLateCalls() async throws {
        try await Task.sleep(for: .milliseconds(300))
    }

    @Test(arguments: [
        (RequestNotice.threadId, ["finished"]),
        (FileNotice.requestThreadId, ["file r1", "finished"]),
        (PermissionNotice.threadId, ["permission r1", "finished"]),
        (ProblemNotice.threadId, ["problem", "finished"]),
        (ConnectedNotice.threadId, ["connected r1", "finished"]),
        ("other", ["finished"]),
    ])
    func aTapFinishesOnceOnTheMainThreadAfterItIsHandled(threadId: String, steps: [String]) async throws {
        notifier.onFileRequestTap = { calls.steps.append("file \($0)") }
        notifier.onPermissionRequestTap = { calls.steps.append("permission \($0)") }
        notifier.onProblemTap = { calls.steps.append("problem") }
        notifier.onConnectedTap = { calls.steps.append("connected \($0)") }
        let delegate: any UNUserNotificationCenterDelegate = notifier

        delegate.userNotificationCenter?(.current(), didReceive: try buildTap(threadId: threadId)) { recordFinish("finished") }
        try await waitForLateCalls()

        #expect(calls.steps == steps)
        #expect(calls.threadsAreMain == [true])
    }

    @Test(arguments: [(false, UNNotificationPresentationOptions([.banner, .list, .sound])), (true, UNNotificationPresentationOptions([.list]))])
    func aNoticeWhileReceptorIsOpenIsAnsweredOnceOnTheMainThread(
        isPassive: Bool,
        options: UNNotificationPresentationOptions
    ) async throws {
        let delegate: any UNUserNotificationCenterDelegate = notifier
        let notification = try buildNotification(threadId: RequestNotice.threadId, isPassive: isPassive)

        delegate.userNotificationCenter?(.current(), willPresent: notification) { recordFinish("\($0.rawValue)") }
        try await waitForLateCalls()

        #expect(calls.steps == ["\(options.rawValue)"])
        #expect(calls.threadsAreMain == [true])
    }

    @Test func aPushFinishesOnceOnTheMainThread() async throws {
        let delegate: any UIApplicationDelegate = AppDelegate(launcher: AppLauncher(createFolder: { throw NotBuilt() }))

        delegate.application?(.shared, didReceiveRemoteNotification: [:]) { recordFinish("\($0.rawValue)") }
        try await waitForLateCalls()

        #expect(calls.steps == ["\(UIBackgroundFetchResult.failed.rawValue)"])
        #expect(calls.threadsAreMain == [true])
    }
}
