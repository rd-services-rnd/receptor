package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.remote.GatewaySignInNotice
import app.receptor.broker.remote.LinkCodeState
import app.receptor.broker.remote.LinkCodeTracker
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.setup.SetupPlace
import receptor.core.wire.HostedGiveUpAsk
import receptor.core.wire.HostedGiveUpClaims
import receptor.core.wire.HostedGiveUpDecision
import receptor.core.wire.HostedGiveUpReport
import receptor.core.connection.HostedKind
import receptor.core.connection.HostedLinkTracker
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayEnrolLink
import receptor.core.gateway.GatewaySignIn
import receptor.core.gateway.SignInConfirmationCheck
import receptor.core.remote.EnrolLinkCheck
import receptor.core.wire.RuntimeHeartbeat

internal class ShellHostedAddress(
    private val app: BrokerApp,
    private val control: () -> ConnectionControl,
) {
    private val hostedLink = HostedLinkTracker()
    private val giveUpClaims = HostedGiveUpClaims(
        findAsk = { app.prefs.hostedGiveUpAsk },
        findSeenAtMs = { app.prefs.hostedGiveUpSeenAtMs },
        saveSeenAtMs = { app.prefs.hostedGiveUpSeenAtMs = it },
        endAsk = { app.prefs.hostedGiveUpAsk = null },
    )

    val awaitingReload: Boolean get() = synchronized(hostedReloadLock) { hostedAwaitingReloadReport }

    fun snapshot() = hostedLink.snapshot()

    fun onStop() {
        hostedLink.reset()
        linkCodes.onStop()
    }

    fun markHostedConfigRead() {
        synchronized(hostedReloadLock) { hostedConfigReadSeq = hostedConfigSeq }
    }

    fun heard(report: receptor.core.wire.RuntimeHeartbeat) {
        report.trafficAtMs.forEach { (path, atMs) -> app.prefs.setTraffic(path, atMs) }
        val isFreshConfig = synchronized(hostedReloadLock) {
            if (hostedConfigReadSeq == hostedConfigSeq) hostedAwaitingReloadReport = false
            !hostedAwaitingReloadReport
        }
        if (isFreshConfig) hostedLink.onReport(report.hostedState, report.hostedError, app.clock.now())
        handleHostedGiveUp(report.hostedGiveUp)
        if (isFreshConfig && app.prefs.parseHostedKind() is HostedKind.Gateway) {
            persistAccountIfChanged(report, app.prefs.gatewayAccount) { app.prefs.gatewayAccount = it }
            persistHostedUrlIfPresent(report.hostedUrl, app.prefs.hostedUrl) { app.prefs.hostedUrl = it }
        }
        linkCodes.onHeartbeat(report.instance, report.error)
        app.changed()
    }

    val isHostedGiveUpPending: Boolean get() = HostedGiveUpDecision.isPending(app.prefs.hostedGiveUpAsk, app.clock.now())

    @Volatile var isHostedGiveUpStartFailed: Boolean = false
        private set

    @Volatile var isHostedGiveUpFailed: Boolean = false
        private set

    fun giveUpHostedAddress() {
        if (app.access.isPaused()) return
        val ask = HostedGiveUpAsk(app.ids.token(HostedGiveUpReport.REQUEST_BYTES), app.clock.now())
        isHostedGiveUpStartFailed = false
        isHostedGiveUpFailed = false
        runHostedGiveUpRequest(
            ask = ask,
            saveAsk = { app.prefs.hostedGiveUpAsk = it },
            wipeSignIn = { app.prefs.gatewaySignIn = GatewaySignIn.None },
            startService = { control().giveUpHosted(ask.request) },
            onStartFailed = { isHostedGiveUpStartFailed = true },
            notifyChanged = { app.changed() },
        )
    }

    private fun handleHostedGiveUp(report: HostedGiveUpReport?) {
        val p = app.prefs
        when (giveUpClaims.claimOnce(report)) {
            HostedGiveUpDecision.Unchanged -> return
            is HostedGiveUpDecision.OwnerGaveUp -> {
                p.gatewaySignIn = GatewaySignIn.None
                isHostedGiveUpStartFailed = false
                isHostedGiveUpFailed = false
                app.audit.record(AuditActor.OWNER, AuditAction.HOSTED_GIVE_UP, p.hostedUrl)
                p.gatewayAccount = null
                p.hostedUrl = ""
                deleteHostedAddress()
            }
            is HostedGiveUpDecision.OwnerGiveUpFailed -> isHostedGiveUpFailed = true
            is HostedGiveUpDecision.GivenUpWithoutOwner -> {
                p.gatewaySignIn = GatewaySignIn.None
                app.audit.record("system", AuditAction.HOSTED_GIVE_UP, p.hostedUrl, HostedGiveUpDecision.NOT_ASKED_OUTCOME)
            }
            is HostedGiveUpDecision.Seen -> Unit
        }
    }

    private fun saveGateway() = saveHostedAddress(HostedKind.GATEWAY, app.relayChoice.gateway, app.relayChoice.controlHost)

    private fun deleteHostedAddress() = saveHostedAddress(hostedKind = "", gatewayUrl = "", control = "")

    @Volatile private var signInNotice: Int? = null

    internal val gatewaySignInNotice: Int? get() = signInNotice ?: GatewaySignInNotice.findExpired(app.prefs.gatewaySignIn, app.clock.now())

    fun startGatewaySignIn(isInSetup: Boolean): String? {
        if (app.access.isPaused()) return null
        val started = GatewaySignIn.start(app.ids.token(GatewaySignIn.VERIFIER_BYTES), app.clock.now())
        app.prefs.changeSetupPlace(if (isInSetup) SetupPlace::goingByAccount else SetupPlace::puttingOff)
        app.prefs.gatewaySignIn = started
        signInNotice = null
        isHostedGiveUpStartFailed = false
        isHostedGiveUpFailed = false
        app.changed()
        return GatewaySignIn.buildSignInUrl(app.relayChoice.gateway, started)
    }

    fun finishGatewaySignIn(link: GatewayEnrolLink) {
        if (app.access.isPaused()) return refuseGatewaySignIn("Gateway sign-in link refused: Receptor is paused")
        val state = app.prefs.gatewaySignIn
        val nowMs = app.clock.now()
        when (val verdict = EnrolLinkCheck.check(state, link, nowMs, app.relayChoice.signingKey)) {
            is EnrolLinkCheck.Verdict.Refuse -> refuseGatewaySignIn(
                verdict.refusal.logEvent, GatewaySignInNotice.link(verdict.refusal, state, nowMs),
            )
            is EnrolLinkCheck.Verdict.Confirm -> {
                app.prefs.gatewaySignIn = verdict.confirming
                signInNotice = null
                app.changed()
            }
        }
    }

    fun refuseUnreadableGatewaySignInLink() = refuseGatewaySignIn(GatewaySignIn.UNREADABLE_LINK_LOG_EVENT)

    private fun refuseGatewaySignIn(logEvent: String, notice: Int = R.string.connect_gateway_sign_in_refused) {
        signInNotice = notice
        BrokerLog.recordFailure(logEvent)
        app.changed()
    }

    fun confirmGatewaySignIn(shown: GatewaySignIn.Confirming) {
        val nowMs = app.clock.now()
        when (val verdict = SignInConfirmationCheck.check(app.prefs.gatewaySignIn, shown, nowMs, app.access.isPaused())) {
            is SignInConfirmationCheck.Verdict.Refuse -> refuseGatewaySignInConfirmation(verdict.refusal, shown, nowMs)
            is SignInConfirmationCheck.Verdict.Grant -> {
                app.audit.record(AuditActor.OWNER, AuditAction.GATEWAY_SIGN_IN, shown.account.value)
                app.prefs.gatewayAccount = shown.account
                app.prefs.gatewaySignIn = verdict.granted
                saveGateway()
            }
        }
    }

    private fun refuseGatewaySignInConfirmation(
        refusal: SignInConfirmationCheck.Refusal, shown: GatewaySignIn.Confirming, nowMs: Long,
    ) {
        BrokerLog.recordFailure(refusal.logEvent)
        if (!refusal.dropsSignIn) return
        app.prefs.gatewaySignIn = GatewaySignIn.None
        signInNotice = GatewaySignInNotice.confirmation(refusal, shown, nowMs)
        app.changed()
    }

    fun declineGatewaySignIn() {
        val confirming = app.prefs.gatewaySignIn as? GatewaySignIn.Confirming ?: return
        app.audit.record(AuditActor.OWNER, AuditAction.GATEWAY_SIGN_IN, confirming.account.value, GatewaySignIn.DECLINED_OUTCOME)
        app.prefs.gatewaySignIn = GatewaySignIn.None
        signInNotice = R.string.connect_gateway_declined
        app.changed()
    }

    fun dropUnfinishedLink() {
        if (app.shell.hasAddress() || app.prefs.gatewaySignIn !is GatewaySignIn.Granted) return
        app.prefs.gatewayAccount?.let { app.audit.record(AuditActor.OWNER, AuditAction.GATEWAY_SIGN_IN, it.value, GatewaySignIn.DECLINED_OUTCOME) }
        app.prefs.gatewaySignIn = GatewaySignIn.None
        app.prefs.gatewayAccount = null
        deleteHostedAddress()
    }

    private val hostedReloadLock = Any()
    private var hostedConfigSeq = 0L
    private var hostedConfigReadSeq = 0L
    private var hostedAwaitingReloadReport = false

    private val linkCodes by lazy { LinkCodeTracker(app.clock, app.scope) { app.changed() } }

    private fun saveHostedAddress(hostedKind: String, gatewayUrl: String, control: String) {
        hostedLink.reset()
        synchronized(hostedReloadLock) {
            hostedConfigSeq++
            hostedAwaitingReloadReport = true
        }
        isHostedGiveUpStartFailed = false
        isHostedGiveUpFailed = false
        app.prefs.hostedKind = hostedKind
        app.prefs.gatewayUrl = gatewayUrl
        app.prefs.hostedControl = control
        linkCodes.reset()
        control().reload()
        app.changed()
    }

    val linkCode: LinkCodeState get() = linkCodes.state

    fun currentLinkCode(): LinkCodeState = linkCodes.current()

    fun startLinkCodeRequest() {
        if (app.access.isPaused()) return
        linkCodes.request(app.runtimeHeartbeat?.instance) { control().createLinkCode() }
    }

    fun handleLinkCode(code: GatewayLinkCode) {
        if (code is GatewayLinkCode.Issued) app.prefs.gatewayAccount = null
        linkCodes.answer(code)
    }

    companion object {
        internal fun runHostedGiveUpRequest(
            ask: HostedGiveUpAsk,
            saveAsk: (HostedGiveUpAsk?) -> Unit,
            wipeSignIn: () -> Unit,
            startService: () -> Boolean,
            onStartFailed: () -> Unit,
            notifyChanged: () -> Unit,
        ) {
            saveAsk(ask)
            if (startService()) {
                wipeSignIn()
            } else {
                saveAsk(null)
                onStartFailed()
            }
            notifyChanged()
        }

        internal fun persistHostedUrlIfPresent(reportedUrl: String?, currentSavedUrl: String, saveUrl: (String) -> Unit) {
            val cleaned = reportedUrl?.takeIf { it.isNotBlank() && it != currentSavedUrl } ?: return
            saveUrl(cleaned)
        }

        private val UNOWNED_HOSTED_STATES = setOf(RuntimeHeartbeat.HOSTED_NOT_LINKED, RuntimeHeartbeat.HOSTED_GIVEN_UP)

        internal fun persistAccountIfChanged(
            report: RuntimeHeartbeat, savedAccount: GatewayAccount?, saveAccount: (GatewayAccount?) -> Unit,
        ) {
            val account = if (report.hostedState in UNOWNED_HOSTED_STATES) null else report.hostedAccount ?: savedAccount
            if (account != savedAccount) saveAccount(account)
        }
    }
}
