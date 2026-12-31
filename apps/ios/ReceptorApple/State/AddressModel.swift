import Foundation
import Observation
import ReceptorCore

@MainActor
@Observable
final class AddressModel {
    private(set) var account: GatewayAccount?
    @ObservationIgnored private var accountPhoneId: String?
    var returnRoute: HomeRoute?
    @ObservationIgnored var onLinkStateChange: (@MainActor () -> Void)?

    var canPair: Bool {
        guard !isPaused, case .asleep(_, true) = wake.address?.linkState else { return false }
        return true
    }

    private(set) var signIn: GatewaySignIn = .none
    private(set) var signInRefusal: SignInRefusal?
    private(set) var enrolmentHost: String?
    private(set) var linkCode: LinkCodeState = .none
    private(set) var isGivingUp = false
    private(set) var hasGiveUpFailed = false

    @ObservationIgnored let wake: PushWake
    @ObservationIgnored let endpoint: RelayEndpoint
    @ObservationIgnored private let owner: OwnerModel
    @ObservationIgnored private let consent: SharingConsent
    @ObservationIgnored private let keychain: KeychainStore
    @ObservationIgnored private let signInStore: KeychainSignInStore
    @ObservationIgnored private let enrolments: KeychainEnrolmentStore
    @ObservationIgnored private let ids: Ids
    @ObservationIgnored private let clock: any Clock

    init(
        wake: PushWake,
        endpoint: RelayEndpoint,
        enrolments: KeychainEnrolmentStore,
        owner: OwnerModel,
        consent: SharingConsent,
        keychain: KeychainStore = KeychainStore(),
        ids: Ids,
        clock: any Clock
    ) {
        self.wake = wake
        self.endpoint = endpoint
        self.owner = owner
        self.consent = consent
        self.keychain = keychain
        signInStore = KeychainSignInStore(keychain: keychain)
        self.enrolments = enrolments
        self.ids = ids
        self.clock = clock
        wake.onLinkStateChange = { [weak self] change in
            self?.handleLinkStateChange(change)
        }
    }

    var progress: HostedAddressProgress {
        HostedAddressProgress.decide(
            signIn: signIn,
            signInRefusal: signInRefusal,
            isEnrolled: enrolmentHost != nil,
            gatewayBase: endpoint.gatewayBase,
            linkState: wake.address?.linkState ?? .off,
            nowMs: clock.nowMs()
        )
    }

    var trouble: AddressTrouble? {
        AddressTrouble.find(
            progress: progress,
            link: wake.address?.linkReading ?? .unknown,
            lastingFailure: wake.address?.lastingFailure
        )
    }

    var isSigningIn: Bool {
        switch signIn {
        case .started(let started): started.isCurrent(at: clock.nowMs())
        case .confirming(let confirming): confirming.isCurrent(at: clock.nowMs())
        case .none, .granted: false
        }
    }

    var isPaused: Bool {
        owner.state.pause.isPaused
    }

    func refresh() async {
        signIn = signInStore.find()
        refreshEnrolment()
        let current = await wake.findCurrentAddress()
        if case .granted(let granted) = signIn, enrolmentHost == nil, current == nil {
            await wake.startAddress(granted)
        }
    }

    func openCallback(_ url: URL) {
        let stored = signInStore.find()
        guard GatewaySignIn.isAppAddress(url.absoluteString), case .started = stored else { return }
        let context = keychain.findAddressValue(.addressContext, as: AddressContext.self)
        finishSignIn(url)
        if let context, context.matches(stored), context.destination == .connect {
            owner.returnToSetup()
        } else {
            returnRoute = .address
        }
    }

    func cancelSignIn() {
        if case .started = signInStore.find() { save(.none) }
    }

    func startSignIn(destination: AddressContext.Destination) -> URL? {
        let started: GatewaySignIn.Started
        do {
            started = try GatewaySignIn.start(verifier: ids.token(bytes: GatewaySignIn.verifierBytes), nowMs: clock.nowMs())
        } catch {
            AppLog.record(.signInStartFailed)
            return nil
        }
        keychain.saveAddressValue(AddressContext(destination: destination, verifier: started.verifier), for: .addressContext)
        save(.started(started))
        signInRefusal = nil
        return URL(string: GatewaySignIn.buildSignInUrl(gatewayBase: endpoint.gatewayBase, started: started))
    }

    func finishSignIn(_ callback: URL) {
        guard let link = GatewaySignIn.parseAppAddress(callback.absoluteString) else {
            AppLog.failureRecorder(GatewaySignIn.unreadableLinkLogEvent)
            signInRefusal = .unusable
            return
        }
        switch EnrolLinkCheck.check(signIn: signInStore.find(), link: link, nowMs: clock.nowMs(), key: endpoint.key) {
        case .confirm(let confirming):
            save(.confirming(confirming))
            signInRefusal = nil
        case .refuse(let refusal):
            AppLog.failureRecorder(refusal.logEvent)
            signInRefusal = refusal.signInRefusal
        }
    }

    func confirm(_ shown: GatewaySignIn.Confirming) async -> OwnerProof {
        if case .refuse(let refusal) = check(shown) { return refuse(refusal) }
        let outcome = await owner.biometric.ask(reason: OwnerReasons.linkAddress(to: shown.account.value))
        guard outcome == .approved else {
            return .notProven(outcome)
        }
        switch check(shown) {
        case .grant(let granted):
            owner.audit.record(actor: OwnerAuditAction.ownerActor, action: OwnerAuditAction.gatewaySignIn.key, detail: shown.account.value)
            owner.refresh()
            var context = keychain.findAddressValue(.addressContext, as: AddressContext.self)
            if context?.matches(.confirming(shown)) != true {
                context = AddressContext(destination: .settings, verifier: shown.verifier)
            }
            context?.account = shown.account
            keychain.saveAddressValue(context, for: .addressContext)
            if context?.destination == .connect { consent.save(.allow) }
            save(.granted(granted))
            await wake.startAddress(granted)
            return .proven
        case .refuse(let refusal):
            return refuse(refusal)
        }
    }

    private func check(_ shown: GatewaySignIn.Confirming) -> SignInConfirmationCheck.Verdict {
        SignInConfirmationCheck.check(stored: signInStore.find(), shown: shown, nowMs: clock.nowMs(), isPaused: isPaused)
    }

    private func refuse(_ refusal: SignInConfirmationCheck.Refusal) -> OwnerProof {
        AppLog.failureRecorder(refusal.logEvent)
        signInRefusal = refusal.signInRefusal
        if refusal.dropsSignIn {
            save(.none)
        }
        return .notProven(.failed)
    }

    func decline(_ shown: GatewaySignIn.Confirming) {
        owner.audit.record(
            actor: OwnerAuditAction.ownerActor,
            action: OwnerAuditAction.gatewaySignIn.key,
            detail: shown.account.value,
            outcome: GatewaySignIn.declinedOutcome
        )
        owner.refresh()
        save(.none)
    }

    func askLinkCode() async {
        guard let address = await wake.findCurrentAddress() else {
            return
        }
        linkCode = .asking
        let code = await address.link.createLinkCode()
        guard wake.address === address else {
            linkCode = .none
            return
        }
        if case .issued = code {
            refreshEnrolment(change: .switchIssued)
        }
        linkCode = .answered(code, answeredAtMs: clock.nowMs())
    }

    func giveUp() async {
        let host = enrolmentHost
        isGivingUp = true
        hasGiveUpFailed = false
        let isDone = await wake.giveUpAddress()
        isGivingUp = false
        guard isDone else {
            hasGiveUpFailed = true
            return
        }
        owner.audit.record(actor: OwnerAuditAction.ownerActor, action: OwnerAuditAction.hostedGiveUp.key, detail: host ?? "")
        owner.refresh()
        forgetAccount()
        enrolmentHost = nil
        linkCode = .none
        save(.none)
    }

    private func handleLinkStateChange(_ change: LinkedAccount.Change) {
        refreshEnrolment(change: change)
        if case .owner = change, case .answered(.issued, _) = linkCode {
            linkCode = .none
        }
        onLinkStateChange?()
    }

    private func forgetAccount() {
        accountPhoneId = nil
        account = nil
        keychain.saveAddressValue(nil as LinkedAccount?, for: .linkedAccount)
    }

    private func refreshEnrolment(change: LinkedAccount.Change = .refresh) {
        let enrolled = enrolments.readEnrolment()
        enrolmentHost = enrolled?.host
        guard let enrolled else {
            accountPhoneId = nil
            account = nil
            return
        }
        let stored = keychain.findAddressValue(.linkedAccount, as: LinkedAccount.self)
        var current = accountPhoneId == enrolled.id
            ? account.map { LinkedAccount(phoneId: enrolled.id, account: $0) }
            : stored
        if case .granted = signIn {
            if let context = keychain.findAddressValue(.addressContext, as: AddressContext.self), context.matches(signIn) {
                current = context.account.map { LinkedAccount(phoneId: enrolled.id, account: $0) } ?? current
            }
            save(.none)
        }
        let resolved = LinkedAccount.resolve(phoneId: enrolled.id, stored: current, change: change)
        accountPhoneId = enrolled.id
        account = resolved?.account
        if stored != resolved || change == .switchIssued {
            keychain.saveAddressValue(resolved, for: .linkedAccount)
        }
    }

    private func save(_ next: GatewaySignIn) {
        if case .none = next { keychain.saveAddressValue(nil as AddressContext?, for: .addressContext) }
        signInStore.save(next)
        signIn = next
    }
}
