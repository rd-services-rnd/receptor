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
            notifications: notifications.findAccess(),
            canApprove: BiometricGate().isReady()
        )
    }

    static func build(
        _ facts: ProblemFacts,
        device: DoctorDevice,
        notifications: IosAccess,
        canApprove: Bool
    ) -> DoctorFacts {
        DoctorFacts(
            device: device,
            link: facts.link,
            backgroundRefresh: facts.backgroundRefresh,
            isLowPowerOn: facts.isLowPowerOn,
            notifications: notifications,
            canApprove: canApprove,
            accessOff: facts.accessOff.filter { $0 != .agentNotifications },
            isActivityIntact: facts.alteration == nil
        )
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
