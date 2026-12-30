import Foundation
import Observation
import ReceptorCore
import ReceptorProtocol
import UIKit

@MainActor
@Observable
final class HostedAddress {
    typealias ReportHandler = @Sendable (PushWakeReport) async -> Void

    private(set) var linkState: HostedLinkState = .off
    private(set) var lastingFailure: String?
    private(set) var linkReading: LinkReading = .unknown
    @ObservationIgnored let socket: URLSessionGatewayWebSocket
    @ObservationIgnored let link: HostedLink
    @ObservationIgnored let driver: PushWakeDriver
    @ObservationIgnored let tokens: PushTokenDelivery
    @ObservationIgnored let activityTokens: ActivityTokenDelivery
    @ObservationIgnored var onStateChange: (@MainActor (HostedLinkState, LinkedAccount.Change) -> Void)?
    @ObservationIgnored private var stateFeed: Task<Void, Never>?
    @ObservationIgnored private var failure: LinkFailure?
    @ObservationIgnored private var failureGrace: Task<Void, Never>?

    private init(
        link: HostedLink,
        driver: PushWakeDriver,
        socket: URLSessionGatewayWebSocket,
        buildRegistrar: (PushTokenKind) -> PushTokenRegistrar
    ) {
        self.socket = socket
        self.link = link
        self.driver = driver
        self.tokens = PushTokenDelivery(registrar: buildRegistrar(.device))
        self.activityTokens = ActivityTokenDelivery(registrar: buildRegistrar(.activity))
    }

    deinit {
        stateFeed?.cancel()
        failureGrace?.cancel()
    }

    static func find(
        context: HostedAddressContext,
        isForeground: Bool,
        onReport: @escaping ReportHandler
    ) async -> HostedAddress? {
        guard let enrolment = await context.store.findEnrolment() else {
            return nil
        }
        return build(context: context, control: enrolment.control, pass: .none, isForeground: isForeground, onReport: onReport)
    }

    static func enrol(
        context: HostedAddressContext,
        granted: GatewaySignIn.Granted,
        isForeground: Bool,
        onReport: @escaping ReportHandler
    ) -> HostedAddress {
        build(context: context, control: context.endpoint.control, pass: .signIn(granted), isForeground: isForeground, onReport: onReport)
    }

    private static func build(
        context: HostedAddressContext,
        control: String,
        pass: HostedEnrolPass,
        isForeground: Bool,
        onReport: @escaping ReportHandler
    ) -> HostedAddress {
        let busy = WakeBusyTracker()
        let gateway = GatewayLink(
            handler: context.handler,
            recordConnection: ConnectionLog.shared.record,
            busy: busy,
            reportUsageLimit: { limit in
                AppLog.record(.hostedUsageLimitReached)
                await context.recordUsageLimit(limit)
            },
            recordFailure: AppLog.failureRecorder
        )
        let (states, stateSink) = AsyncStream.makeStream(of: (HostedLinkState, LinkedAccount.Change).self)
        let http = URLSessionGatewayHttp()
        let socket = URLSessionGatewayWebSocket()
        let link = HostedLink(
            control: control,
            pass: pass,
            store: context.store,
            gateway: gateway,
            http: http,
            webSocket: socket,
            recordFailure: AppLog.failureRecorder,
            socketHeaders: readSocketHeaders(),
            reconnect: .onDemand,
            onStateChange: { state, change in stateSink.yield((state, change)) },
            onConnectionReady: context.markConnectionReady
        )
        let driver = PushWakeDriver(
            machine: PushWakeMachine(isForeground: isForeground),
            link: HostedLinkWakePort(link: link, gateway: gateway, notifyOwner: leaveApprovalNoticeToRequestNotifier),
            clock: SystemClock(),
            sleeper: SystemGatewaySleeper(),
            recordFailure: AppLog.failureRecorder,
            recordConnection: ConnectionLog.shared.record,
            onReport: onReport
        )
        let address = HostedAddress(link: link, driver: driver, socket: socket) { kind in
            PushTokenRegistrar(
                kind: kind,
                http: http,
                enrolments: context.store,
                controlBase: HostedLink.controlBase(for: control),
                bundleId: StorageNames.keychainService,
                environment: PushTokenRegistrar.environment(for: Bundle.main.object(forInfoDictionaryKey: "ReceptorAPSEnvironment") as? String)
            )
        }
        address.stateFeed = Task { [weak address] in
            await busy.attach(driver)
            for await (state, change) in states {
                address?.showLinkState(state, change: change)
                await driver.handle(linkState: state)
            }
        }
        return address
    }

    static var deviceName: String { UIDevice.current.name }

    static func readSocketHeaders() -> PhoneSocketHeaders {
        .of(appVersion: AppVersion.find(), deviceName: deviceName)
    }

    private func showLinkState(_ state: HostedLinkState, change: LinkedAccount.Change) {
        linkState = state
        linkReading = LinkReading.decide(after: linkReading, state: state, isFromRelay: change.isFromRelay)
        follow(LinkFailure.find(after: failure, state: state, nowMs: SystemClock().nowMs()))
        onStateChange?(state, change)
    }

    func forgetFailure() {
        follow(nil)
    }

    private func follow(_ next: LinkFailure?) {
        failure = next
        failureGrace?.cancel()
        guard let next else {
            lastingFailure = nil
            return
        }
        let graceLeftMs = next.toGraceLeftMs(nowMs: SystemClock().nowMs())
        guard graceLeftMs > 0 else {
            lastingFailure = next.message
            return
        }
        failureGrace = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(graceLeftMs))
            guard !Task.isCancelled else { return }
            self?.lastingFailure = next.message
        }
    }

    private nonisolated static func leaveApprovalNoticeToRequestNotifier(_ requestId: String) async {
        AppLog.record(.wakeApprovalLeftToRequestNotice)
    }
}
