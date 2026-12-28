import ReceptorCore
import Synchronization

final class IosAccessAnswer: Sendable {
    static let calendar = IosAccessAnswer()
    static let reminders = IosAccessAnswer()

    private let isAllowed = Mutex<Bool?>(nil)

    func record(isAllowed: Bool) {
        self.isAllowed.withLock { $0 = isAllowed }
    }

    func settle(_ status: IosAccess) -> IosAccess {
        status.settle(isAllowed: isAllowed.withLock { $0 })
    }
}
