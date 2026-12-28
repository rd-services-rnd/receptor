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

        let receipt = PushReceiptReading.read(kind: .background, sentAtMs: nil, receivedAtMs: 0, device: device)

        #expect(receipt.isCharging == false)
        #expect(receipt.batteryPercent == 60)
        #expect(device.isBatteryMonitoringEnabled == isMonitored)
    }

    @Test func aReceiptHoldsTheKindAndDelayOfItsPush() {
        let receipt = PushReceiptReading.read(kind: .alert, sentAtMs: 1_000, receivedAtMs: 3_500)

        #expect(receipt.pushKind == .alert)
        #expect(receipt.pushDelayMs == 2_500)
        #expect(receipt.isLowPowerOn == ProcessInfo.processInfo.isLowPowerModeEnabled)
        #expect(receipt.backgroundRefresh != nil)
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
