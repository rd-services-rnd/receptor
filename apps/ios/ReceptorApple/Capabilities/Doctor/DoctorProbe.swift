import Foundation
import ReceptorCore
import UIKit

@MainActor
enum DoctorProbe {
    static func readFacts(problems: OwnerProblems) async -> DoctorFacts {
        await problems.check()
        let notifications = NoticeAccessSource()
        await notifications.refresh()
        return build(
            problems.facts,
            device: readDevice(),
            backgroundRefresh: toBackgroundRefresh(UIApplication.shared.backgroundRefreshStatus),
            isLowPowerOn: ProcessInfo.processInfo.isLowPowerModeEnabled,
            notifications: notifications.findAccess(),
            canApprove: BiometricGate().isReady()
        )
    }

    static func build(
        _ facts: ProblemFacts,
        device: DoctorDevice,
        backgroundRefresh: BackgroundRefresh,
        isLowPowerOn: Bool,
        notifications: IosAccess,
        canApprove: Bool
    ) -> DoctorFacts {
        DoctorFacts(
            device: device,
            link: facts.link,
            backgroundRefresh: backgroundRefresh,
            isLowPowerOn: isLowPowerOn,
            notifications: notifications,
            canApprove: canApprove,
            accessOff: facts.accessOff.filter { $0 != .agentNotifications },
            isActivityIntact: facts.alteration == nil
        )
    }

    static func toBackgroundRefresh(_ status: UIBackgroundRefreshStatus) -> BackgroundRefresh {
        switch status {
        case .available: .on
        case .denied: .off
        case .restricted: .restricted
        @unknown default: .restricted
        }
    }

    private static func readDevice() -> DoctorDevice {
        DoctorDevice(
            model: readModel(),
            noun: DeviceWord.noun,
            system: UIDevice.current.systemName,
            systemVersion: UIDevice.current.systemVersion,
            receptorVersion: AppVersion.find()
        )
    }

    private static func readModel() -> String {
        var name = utsname()
        uname(&name)
        return withUnsafeBytes(of: &name.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }
}
