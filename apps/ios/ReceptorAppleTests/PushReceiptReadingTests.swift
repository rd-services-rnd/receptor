import ReceptorCore
import Testing
import UIKit
@testable import Receptor

@MainActor
struct PushReceiptReadingTests {
    private final class FakeDevice: UIDevice {
        private var isMonitored = false
        override var isBatteryMonitoringEnabled: Bool {
            get { isMonitored }
            set { isMonitored = newValue }
        }
        override var batteryState: UIDevice.BatteryState { isMonitored ? .unplugged : .unknown }
        override var batteryLevel: Float { isMonitored ? 0.62 : -1 }
    }

    @Test(arguments: [false, true])
    func readingTheBatteryLeavesMonitoringAsItWas(isMonitored: Bool) {
        let device = FakeDevice()
        device.isBatteryMonitoringEnabled = isMonitored

        let receipt = PushReceiptReading.read(PushWakeSignal(wakeId: "w1", kind: .background), sentAtMs: nil, receivedAtMs: 0, device: device)

        #expect(receipt.isCharging == false)
        #expect(receipt.batteryPercent == 60)
        #expect(device.isBatteryMonitoringEnabled == isMonitored)
    }

    @Test func aReceiptHoldsTheKindAndDelayOfItsPush() {
        let wakeId = String(repeating: "a1", count: 16)
        let signal = PushWakeSignal(wakeId: wakeId, kind: .alert)
        let receipt = PushReceiptReading.read(signal, sentAtMs: 1_000, receivedAtMs: 3_500, areLiveActivitiesOn: false)

        #expect(receipt.pushKind == .alert)
        #expect(receipt.pushDelayMs == 2_500)
        #expect(receipt.isLowPowerOn == ProcessInfo.processInfo.isLowPowerModeEnabled)
        #expect(receipt.backgroundRefresh != nil)
        #expect(receipt.wakeId?.value == wakeId)
        #expect(receipt.sentAtMs == 1_000)
        #expect(receipt.isProtectedDataAvailable != nil)
        #expect(receipt.wasAppRunning != nil)
        #expect(receipt.areLiveActivitiesOn == false)
    }

    @Test(arguments: [
        (UIDevice.BatteryState.charging, Bool?.some(true)),
        (.full, true),
        (.unplugged, false),
        (.unknown, nil),
    ])
    func aFullBatteryOnPowerCountsAsCharging(state: UIDevice.BatteryState, isCharging: Bool?) {
        #expect(PushReceiptReading.toCharging(state) == isCharging)
    }
}
