import Foundation
import ReceptorCore
import UIKit

final class AppDelegate: NSObject, UIApplicationDelegate {
    let launcher: AppLauncher

    override convenience init() {
        self.init(launcher: AppLauncher())
    }

    init(launcher: AppLauncher) {
        self.launcher = launcher
        super.init()
    }

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        AppRunTime.recordLaunch()
        ConnectionLog.shared.record(.processStarted(lastStop: .unknown))
        Task.detached(priority: .utility) { SharedReports.deleteLeftovers() }
        launcher.onStart = {
            if SigningTeam.current.canReceivePush {
                application.registerForRemoteNotifications()
            }
        }
        PhotoSearchBackgroundWork.register { [launcher] in
            await MainActor.run {
                launcher.startIfReady()
                return launcher.assembly?.photoSearchBackground
            }
        }
        launcher.watchForUnlock()
        launcher.startIfReady()
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        guard let assembly = launcher.assembly else {
            return
        }
        Task { await assembly.wake.registerPushToken(deviceToken) }
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: any Error) {
        AppLog.record(.pushRegistrationFailed)
    }

    func application(
        _ application: UIApplication,
        didReceiveRemoteNotification userInfo: [AnyHashable: Any],
        fetchCompletionHandler completionHandler: @escaping @Sendable (UIBackgroundFetchResult) -> Void
    ) {
        Task { @MainActor in
            completionHandler(await handlePush(userInfo))
        }
    }

    private func handlePush(_ userInfo: [AnyHashable: Any]) async -> UIBackgroundFetchResult {
        launcher.startIfReady()
        guard let assembly = launcher.assembly else {
            return .failed
        }
        let result = await assembly.wake.handlePush(PushWake.toPayload(userInfo))
        assembly.problems.checkSoon()
        return result
    }
}
