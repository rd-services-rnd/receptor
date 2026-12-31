package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import app.receptor.broker.phone.BuildInfo
import app.receptor.broker.sandbox.ShellSandboxCalls
import receptor.core.audit.AuditAction
import receptor.core.doctor.ShellCondition
import receptor.core.doctor.ShellReport
import receptor.core.policy.LateHeartbeat
import receptor.core.policy.ShellStop
import receptor.core.files.FileLinkAddress
import receptor.core.http.PublicAddress
import receptor.core.connection.HostedLinkFailure
import receptor.core.connection.ListenPort
import receptor.core.connection.PortNumber
import receptor.core.gateway.GatewayLinkCode
import receptor.core.gateway.GatewayEnrolLink
import receptor.core.gateway.GatewaySignIn
import receptor.core.remote.ConnectionRef
import receptor.core.wire.RuntimeHeartbeat
import android.content.ComponentName
import android.content.Intent
import java.util.concurrent.atomic.AtomicReference

class ShellControl(private val app: BrokerApp) {
    private val control by lazy { ConnectionControl(app, app.connectionHost) }
    private val hosted = ShellHostedAddress(app) { control }
    val sandbox = ShellSandboxCalls(app)
    val agentPhones = AgentPhones(app) { app.connectionHost.findAgentPhones() }

    data class Status(
        val isCodeInstalled: Boolean,
        val condition: ShellCondition,
        val heardAgoMs: Long?,
        val running: Boolean,
        val error: String?,
        val tailnetIp: String?,
        val tailnetName: String?,
        val takenPorts: Set<ListenPort>,
        val readyConnections: Set<ConnectionRef>?,
        val hostedState: String,
        val hostedUrl: String?,
        val hostedError: String?,
        val hostedConnectingSinceMs: Long? = null,
        val hostedLastFailure: HostedLinkFailure = HostedLinkFailure.None,
    ) {
        val isLinkOnline: Boolean get() = hostedState == RuntimeHeartbeat.HOSTED_ASLEEP
    }

    fun status(): Status {
        val hb = app.shellHeartbeats.lastReport
        val heardAgoMs = app.shellHeartbeats.findReportAgoMs()
        val awaitingReload = hosted.awaitingReload
        val link = hosted.snapshot()
        val report = if (hb == null || heardAgoMs == null) ShellReport.None else ShellReport.Received(hb.isRunning, heardAgoMs)
        return Status(
            isCodeInstalled = BuildInfo.findInstalled(app, PACKAGE) != null,
            condition = ShellCondition.build(app.access.isPaused(), hb?.error, report, app.shellHeartbeats.expectedReportForMs()),
            heardAgoMs = heardAgoMs,
            running = hb?.isRunning == true,
            error = hb?.error,
            tailnetIp = hb?.tailnetIp,
            tailnetName = hb?.tailnetName,
            takenPorts = hb?.takenPorts.orEmpty(),
            readyConnections = hb?.ready,
            hostedState = if (awaitingReload) RuntimeHeartbeat.HOSTED_OFF else (hb?.hostedState ?: RuntimeHeartbeat.HOSTED_OFF),
            hostedUrl = if (awaitingReload) null else hb?.hostedUrl,
            hostedError = if (awaitingReload) null else hb?.hostedError,
            hostedConnectingSinceMs = link.connectingSinceMs,
            hostedLastFailure = link.lastFailure,
        )
    }

    fun markHostedConfigRead() = hosted.markHostedConfigRead()

    fun heard(report: RuntimeHeartbeat) = hosted.heard(report)

    val isHostedGiveUpPending get() = hosted.isHostedGiveUpPending
    val isHostedGiveUpStartFailed get() = hosted.isHostedGiveUpStartFailed
    val isHostedGiveUpFailed get() = hosted.isHostedGiveUpFailed
    internal val gatewaySignInNotice get() = hosted.gatewaySignInNotice
    val linkCode get() = hosted.linkCode

    fun giveUpHostedAddress() = hosted.giveUpHostedAddress()
    fun startGatewaySignIn(isInSetup: Boolean) = hosted.startGatewaySignIn(isInSetup)
    fun finishGatewaySignIn(link: GatewayEnrolLink) = hosted.finishGatewaySignIn(link)
    fun refuseUnreadableGatewaySignInLink() = hosted.refuseUnreadableGatewaySignInLink()
    fun confirmGatewaySignIn(shown: GatewaySignIn.Confirming) = hosted.confirmGatewaySignIn(shown)
    fun declineGatewaySignIn() = hosted.declineGatewaySignIn()
    fun dropUnfinishedLink() = hosted.dropUnfinishedLink()
    fun currentLinkCode() = hosted.currentLinkCode()
    fun startLinkCodeRequest() = hosted.startLinkCodeRequest()
    fun handleLinkCode(code: GatewayLinkCode) = hosted.handleLinkCode(code)

    fun recordIfLate(report: receptor.core.wire.RuntimeHeartbeat) {
        val stop = stopSent.get()
        val late = LateHeartbeat.find(stop, report.instance, System.currentTimeMillis()) ?: return
        if (!stopSent.compareAndSet(stop, ShellStop.NoneSent)) return
        app.audit.record("system", AuditAction.SHELL_LATE_HEARTBEAT, "instance ${late.instance}, ${late.sinceStopSeconds} s after the stop")
    }

    private val stopSent = AtomicReference<ShellStop>(ShellStop.NoneSent)

    fun start() {
        if (app.access.isPaused()) return
        app.shellHeartbeats.expectReportFromNow()
        control.start()
        app.changed()
    }

    fun stop() = sendStop(onStopped = {})

    fun restart() = sendStop(onStopped = ::start)

    private fun sendStop(onStopped: () -> Unit) {
        hosted.onStop()
        stopSent.set(ShellStop.build(app.runtimeHeartbeat?.instance, System.currentTimeMillis()))
        app.shellHeartbeats.forget()
        control.stop()
        onStopped()
        app.changed()
    }

    fun reload() = control.reload()

    fun report(): Boolean {
        if (app.access.isPaused()) return false
        return control.report()
    }

    fun ask(permissions: Array<String>): Intent =
        Intent().setComponent(ComponentName(PACKAGE, "$PACKAGE.PermissionActivity"))
            .putExtra(receptor.core.android.PermissionInput.EXTRA_PERMISSIONS, permissions)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun findLocalAddress(): String? = "http://127.0.0.1:$PORT/mcp".takeIf { ListenPort.THIS_PHONE !in status().takenPorts }

    fun tailnetAddress(): String? {
        val s = status()
        if (ListenPort.TAILNET in s.takenPorts) return null
        val host = s.tailnetName ?: s.tailnetIp ?: return null
        return "http://$host:$PORT/mcp"
    }

    private fun getAddressSources(): PublicAddress.Sources {
        val p = app.prefs
        val status = status()
        return PublicAddress.Sources(p.parseHostedKind(), p.hostedUrl, status.hostedUrl, status.hostedState)
    }

    fun findPublicAddress(): PublicAddress? = PublicAddress.find(getAddressSources())

    fun isAddressOutOfReach(): Boolean = PublicAddress.isOutOfReach(getAddressSources())

    fun hasAddress(): Boolean = findPublicAddress() != null || isAddressOutOfReach()

    fun publicAddress(): String? = findPublicAddress()?.url

    fun findFileLinkAddress(): FileLinkAddress? {
        val heartbeat = app.runtimeHeartbeat
        return FileLinkAddress.find(getAddressSources(), heartbeat?.hostedRoute, heartbeat?.tailnetBase)
    }

    companion object {
        const val PACKAGE = BrokerApp.FRONT_SHELL_PACKAGE
        const val PORT = PortNumber.PRIVATE
    }
}
