import Foundation
import Observation
import ReceptorCore
import UIKit
import UserNotifications

@MainActor
@Observable
final class PushWake {
    typealias AddressFinder = @MainActor (_ isForeground: Bool, _ onReport: @escaping HostedAddress.ReportHandler) async -> HostedAddress?
    typealias AddressEnroller = @MainActor (
        _ granted: GatewaySignIn.Granted,
        _ isForeground: Bool,
        _ onReport: @escaping HostedAddress.ReportHandler
    ) -> HostedAddress?

    static let wakeBudgetMs: Int64 = 25_000

    private(set) var address: HostedAddress? {
        didSet {
            if oldValue != nil, address == nil {
                onAddressEnd?()
            }
        }
    }
    @ObservationIgnored var onAddressEnd: (@MainActor () -> Void)?
    @ObservationIgnored var onLinkStateChange: (@MainActor (LinkedAccount.Change) -> Void)?
    @ObservationIgnored private let findAddress: AddressFinder
    @ObservationIgnored private let enrolAddress: AddressEnroller
    @ObservationIgnored private var isForeground = false
    @ObservationIgnored private var deviceToken: Data?
    @ObservationIgnored private var liveActivities = LiveActivityFacts()
    @ObservationIgnored private var finding: Task<HostedAddress?, Never>?
    @ObservationIgnored private let waiters = PushWakeWaiters()
    @ObservationIgnored private let grace = BackgroundGrace(record: ConnectionLog.shared.record)
    @ObservationIgnored private let network = NetworkWatch()

    @ObservationIgnored let isBlocked: @MainActor () -> Bool

    init(
        isBlocked: @escaping @MainActor () -> Bool = { false },
        findAddress: @escaping AddressFinder,
        enrolAddress: @escaping AddressEnroller
    ) {
        self.isBlocked = isBlocked
        self.findAddress = findAddress
        self.enrolAddress = enrolAddress
    }

    nonisolated static func toPayload(_ userInfo: [AnyHashable: Any]) -> Data {
        let fields = Dictionary(
            userInfo.compactMap { key, value in (key as? String).map { ($0, value) } },
            uniquingKeysWith: { first, _ in first }
        )
        do {
            return try JSONSerialization.data(withJSONObject: fields)
        } catch {
            AppLog.record(.pushWakeUnreadable)
            return Data()
        }
    }

    static func toFetchResult(_ outcome: PushWakeOutcome?) -> UIBackgroundFetchResult {
        switch outcome {
        case .served: .newData
        case .idle, .noData, .paused: .noData
        case .failed, .retired, nil: .failed
        }
    }

    func watchForeground() {
        let centre = NotificationCenter.default
        centre.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in await self?.handleForeground(true) }
        }
        centre.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in await self?.handleForeground(false) }
        }
        if UIApplication.shared.applicationState == .active {
            Task { await handleForeground(true) }
        }
    }

    func watchNetwork() {
        network.start { [weak self] signal in
            guard let event = NetworkPathChange.toWakeEvent(signal) else {
                return
            }
            Task { @MainActor in await self?.address?.driver.handle(event) }
        }
    }

    func handleAskStart(requestId: String) async {
        guard let address else {
            return
        }
        await address.driver.handle(.approvalRequired(requestId: requestId))
    }

    func registerPushToken(_ deviceToken: Data) async {
        self.deviceToken = deviceToken
        guard let address = await findCachedAddress() else {
            AppLog.record(.pushTokenWithoutAddress)
            return
        }
        guard self.deviceToken == deviceToken else { return }
        await address.tokens.send(deviceToken)
    }

    func handleLiveActivities(_ facts: LiveActivityFacts) async {
        liveActivities = facts
        guard let wanted = facts.wantedRegistration, let address = await findCachedAddress(), liveActivities == facts else { return }
        await address.activityTokens.send(wanted, at: .changed)
    }

    func findCurrentAddress() async -> HostedAddress? {
        await findCachedAddress()
    }

    func handleAccessChange() async {
        if isBlocked() {
            waiters.finishAll()
            let previous = address
            address = nil
            await previous?.link.stop()
        } else {
            await handleForeground(isForeground)
        }
    }

    func startAddress(_ granted: GatewaySignIn.Granted) async {
        if let address {
            await address.link.stop()
            self.address = nil
        }
        guard await findCachedAddress() == nil, !isBlocked() else {
            return
        }
        address = enrolAddress(granted, isForeground) { [weak self] report in
            await self?.handleReport(report)
        }
        guard let address else {
            return
        }
        watch(address)
        await address.driver.handle(.enrolmentChanged(isEnrolled: true))
        await address.driver.handle(isForeground ? .foregroundEntered : .backgroundEntered(budgetMs: Self.wakeBudgetMs))
    }

    func giveUpAddress() async -> Bool {
        guard let address = await findCachedAddress() else {
            return true
        }
        await address.tokens.delete()
        await address.link.giveUp(request: nil, deviceNoun: DeviceWord.noun)
        guard await address.link.state == .givenUp else {
            await address.tokens.restore(deviceToken)
            return false
        }
        await address.driver.handle(.enrolmentChanged(isEnrolled: false))
        self.address = nil
        return true
    }

    func handleOwnerPause(isPaused: Bool) async {
        guard let address else {
            return
        }
        if !isPaused { address.forgetFailure() }
        await address.driver.handle(isPaused ? .ownerPaused : .ownerResumed)
    }

    func handlePush(
        _ payload: Data,
        hold: BackgroundGrace = PushWake.buildHold()
    ) async -> UIBackgroundFetchResult {
        guard !isBlocked() else { return .noData }
        guard let signal = PushWakePayloadParser.find(from: payload) else {
            AppLog.record(.pushWakeUnreadable)
            return .noData
        }
        recordReceived(signal, sentAtMs: PushWakePayloadParser.findSentAtMs(from: payload))
        return Self.toFetchResult(await answer(signal, hold: hold))
    }

    static func buildHold() -> BackgroundGrace {
        BackgroundGrace(budgetMs: wakeBudgetMs, record: ConnectionLog.shared.record)
    }

    static func buildStartHold() -> BackgroundGrace {
        BackgroundGrace(record: ConnectionLog.shared.record)
    }

    func recordReceived(_ signal: PushWakeSignal, sentAtMs: Int64?) {
        let receipt = PushReceiptReading.read(
            signal, sentAtMs: sentAtMs, receivedAtMs: SystemClock().nowMs(), areLiveActivitiesOn: liveActivities.isAllowed
        )
        ConnectionLog.shared.record(.wakeChanged(wake: .pushReceived, afterMs: 0, push: receipt))
        AppLog.record(.pushWakeReceived)
    }

    func answer(_ signal: PushWakeSignal, hold: BackgroundGrace = PushWake.buildHold()) async -> PushWakeOutcome? {
        guard !isBlocked() else { return .noData }
        let receivedAt = ContinuousClock.now
        let budgetMs = hold.begin { [weak self, key = ObjectIdentifier(hold)] in
            AppLog.record(.pushWakeOutOfTime)
            guard let self else { return }
            self.waiters.expire(key) { self.expireBackgroundBudget() }
        }
        defer { hold.end() }
        return await waiters.wait(for: signal.wakeId, grace: hold) {
            Task {
                let address = await findCachedAddress()
                guard waiters.isPending(signal.wakeId, startedBy: hold) else { return }
                guard let address else {
                    AppLog.record(.pushWakeWithoutAddress)
                    waiters.finish(signal.wakeId, outcome: .noData)
                    return
                }
                let remainingMs = max(grace.timeLeftMs, budgetMs - receivedAt.elapsedMs)
                await address.driver.handleReceivedPush(signal, budgetMs: remainingMs, receivedAt: receivedAt)
            }
        }
    }

    private func handleForeground(_ isForeground: Bool) async {
        Task { _ = await ConnectionLog.shared.journal.snapshot() }
        let isReopening = isForeground && !self.isForeground
        self.isForeground = isForeground
        if isForeground, deviceToken == nil, SigningTeam.current.canReceivePush {
            UIApplication.shared.registerForRemoteNotifications()
        }
        guard let address = await findCachedAddress() else {
            return
        }
        if isForeground {
            grace.end()
            if isReopening { address.forgetFailure() }
            await address.driver.handle(.foregroundEntered)
            if let deviceToken, self.address === address {
                await address.tokens.send(deviceToken)
            }
            if let wanted = liveActivities.wantedRegistration, self.address === address {
                await address.activityTokens.send(wanted, at: .opened)
            }
            return
        }
        let budgetMs = grace.begin { [weak self] in self?.expireBackgroundBudget() }
        await address.driver.handle(.backgroundEntered(budgetMs: budgetMs))
    }

    private func watch(_ address: HostedAddress) {
        address.onStateChange = { [weak self, weak address] state, change in
            guard let self, let address, self.address === address else {
                return
            }
            self.onLinkStateChange?(change)
            guard case .asleep = state else { return }
            Task {
                guard self.address === address, let token = self.deviceToken else { return }
                await address.tokens.send(token, onlyIfNeeded: true)
            }
            Task {
                guard self.address === address, let wanted = self.liveActivities.wantedRegistration else { return }
                await address.activityTokens.send(wanted, at: .linked)
            }
        }
    }

    private func handleReport(_ report: PushWakeReport) {
        switch report {
        case .wakeServed:
            Self.removeServedAlert(report)
        case .wakeFinished(let wakeId, let outcome):
            waiters.finish(wakeId, outcome: outcome)
            if outcome == .served {
                Self.removeServedAlert(report)
            }
        case .enrolmentForgotten:
            AppLog.record(.hostedEnrolmentForgotten)
            address = nil
        }
    }

    private static func removeServedAlert(_ report: PushWakeReport) {
        UNUserNotificationCenter.current().getDeliveredNotifications { notifications in
            let ids = notifications.compactMap { notification -> String? in
                let request = notification.request
                guard request.trigger is UNPushNotificationTrigger,
                      report.dismisses(toPayload(request.content.userInfo)) else { return nil }
                return request.identifier
            }
            if !ids.isEmpty {
                UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ids)
            }
        }
    }

    private func expireBackgroundBudget() {
        guard waiters.canClose(isForeground: isForeground, leaving: grace), let address else { return }
        address.socket.closeDuringExpiry()
        Task {
            guard waiters.canClose(isForeground: isForeground, leaving: grace), self.address === address else { return }
            await address.driver.handle(.backgroundBudgetExpiring)
        }
    }

    private func findCachedAddress() async -> HostedAddress? {
        guard !isBlocked() else { return nil }
        if let address {
            return address
        }
        if let finding {
            let found = await finding.value
            return isBlocked() ? nil : found
        }
        let lookup = Task { await lookUpAddress() }
        finding = lookup
        let found = await lookup.value
        finding = nil
        return isBlocked() ? nil : found
    }

    private func lookUpAddress() async -> HostedAddress? {
        let found = await findAddress(isForeground) { [weak self] report in
            await self?.handleReport(report)
        }
        guard !isBlocked() else { return nil }
        if let found, address == nil {
            address = found
            watch(found)
        }
        return address
    }
}
