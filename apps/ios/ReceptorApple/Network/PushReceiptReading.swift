import ReceptorCore
import UIKit

@MainActor
enum PushReceiptReading {
    static func read(
        kind: PushWakeOpenWireNames.ProvisionalWakeKind,
        sentAtMs: Int64?,
        receivedAtMs: Int64,
        device: UIDevice = .current
    ) -> PushReceipt {
        let battery = readBattery(device)
        return PushReceipt(
            pushKind: kind,
            pushDelayMs: PushReceipt.delayMs(sentAtMs: sentAtMs, receivedAtMs: receivedAtMs),
            isCharging: toCharging(battery.state),
            batteryPercent: PushReceipt.roundBatteryPercent(battery.level),
            isLowPowerOn: ProcessInfo.processInfo.isLowPowerModeEnabled,
            backgroundRefresh: DoctorProbe.toBackgroundRefresh(UIApplication.shared.backgroundRefreshStatus)
        )
    }

    static func toCharging(_ state: UIDevice.BatteryState) -> Bool? {
        switch state {
        case .charging, .full: true
        case .unplugged: false
        case .unknown: nil
        @unknown default: nil
        }
    }

    private static func readBattery(_ device: UIDevice) -> (state: UIDevice.BatteryState, level: Float) {
        let wasMonitored = device.isBatteryMonitoringEnabled
        device.isBatteryMonitoringEnabled = true
        defer { device.isBatteryMonitoringEnabled = wasMonitored }
        return (device.batteryState, device.batteryLevel)
    }
}
