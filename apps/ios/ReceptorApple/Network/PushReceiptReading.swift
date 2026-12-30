import ReceptorCore
import UIKit

@MainActor
enum PushReceiptReading {
    static func read(
        _ signal: PushWakeSignal,
        sentAtMs: Int64?,
        receivedAtMs: Int64,
        areLiveActivitiesOn: Bool? = nil,
        device: UIDevice = .current
    ) -> PushReceipt {
        let battery = readBattery(device)
        return PushReceipt(
            pushKind: signal.kind,
            pushDelayMs: PushReceipt.delayMs(sentAtMs: sentAtMs, receivedAtMs: receivedAtMs),
            isCharging: toCharging(battery.state),
            batteryPercent: PushReceipt.roundBatteryPercent(battery.level),
            isLowPowerOn: WakeReading.isLowPowerOn,
            backgroundRefresh: WakeReading.backgroundRefresh,
            wakeId: signal.requestId,
            sentAtMs: sentAtMs,
            isProtectedDataAvailable: UIApplication.shared.isProtectedDataAvailable,
            wasAppRunning: AppRunTime.wasAppRunning,
            areLiveActivitiesOn: areLiveActivitiesOn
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
