import Foundation
import ReceptorCore

actor WakeBusyTracker: GatewayBusyTracker {
    private var driver: PushWakeDriver?
    private var openIds: [String] = []
    private var nextId: UInt64 = 0

    func attach(_ driver: PushWakeDriver) {
        self.driver = driver
    }

    func begin() async {
        nextId += 1
        let id = String(nextId)
        openIds.append(id)
        await driver?.handle(.requestStarted(id: id))
    }

    func end() async {
        guard !openIds.isEmpty else {
            AppLog.record(.wakeRequestEndWithoutStart)
            return
        }
        let id = openIds.removeFirst()
        await driver?.handle(.requestFinished(id: id))
    }
}
