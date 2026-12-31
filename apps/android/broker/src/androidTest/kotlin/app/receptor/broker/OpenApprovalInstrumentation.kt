package app.receptor.broker

import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK
import android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import app.receptor.broker.approval.ApprovalHooks
import app.receptor.broker.approval.Approvals
import app.receptor.broker.connection.AgentPhones
import app.receptor.broker.ui.Route
import app.receptor.uikit.R as KitR
import app.receptor.uikit.check.DeviceCheckRun
import java.net.URLEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.agents.AdditionTicket
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.ConnectedPhone
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connection.HostedKind
import receptor.core.sha256B64Url
import receptor.server.hosted.PhoneAdditions

class OpenApprovalInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val app by lazy { targetContext.applicationContext as BrokerApp }
    private val addPhone by lazy { targetContext.getString(R.string.agent_phones_add) }
    private val approvalTitle by lazy { targetContext.getString(R.string.approval_add_phone) }
    private val review by lazy { targetContext.getString(R.string.common_review) }
    private val cancel by lazy { targetContext.getString(KitR.string.common_cancel) }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        seed()
        run.check("leaving an open approval and coming back shows it again") {
            withOpenApproval {
                leaveReceptor()
                openReceptor()
                waitForText(approvalTitle)
            }
        }
        run.check("closing an open approval leaves a way back to it") {
            withOpenApproval {
                goBack()
                waitForText(review)
            }
        }
        run.check("a closed approval opens again only when asked") {
            withOpenApproval {
                goBack()
                leaveReceptor()
                openReceptor()
                waitForText(review)
                SystemClock.sleep(SETTLE_MS)
                tap(review)
                waitForText(approvalTitle)
            }
        }
        run.check("a request cancelled from the page that asked says it was not added") {
            withOpenApproval {
                goBack()
                tap(cancel)
                waitForText(targetContext.getString(R.string.agent_phones_not_added))
                waitForText(addPhone)
            }
        }
        run.check("an approval that ran out while Receptor was away says so on the page that asked") {
            replaceField(app, "approvals", Approvals(ApprovalHooks.forBroker(app, signInTimeoutMs = SHORT_TIMEOUT_MS)))
            withOpenApproval {
                leaveReceptor()
                waitUntil("the request did not run out", SHORT_TIMEOUT_MS + TIMEOUT_MS) { app.approvals.pending().isEmpty() }
                openReceptor()
                waitForText(targetContext.getString(R.string.approval_ran_out_addition))
                waitForText(addPhone)
            }
        }
        run.finish()
    }

    private fun seed() {
        app.prefs.acceptTerms()
        app.prefs.hostedKind = HostedKind.GATEWAY
        app.prefs.gatewayUrl = GATEWAY
        app.prefs.hostedUrl = "$GATEWAY/mcp"
        replaceField(app.shell, "agentPhones", AgentPhones(app, fetchMetadata = { METADATA }) { OneOtherPhone })
    }

    private fun replaceField(owner: Any, name: String, value: Any) =
        owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)

    private fun withOpenApproval(verify: () -> Unit) {
        val activity = startActivitySync(Intent(targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as MainActivity
        try {
            runOnMainSync { activity.nav.push(Route.Connect(ConnectStep.AddClient(ConnectClient.CLAUDE))) }
            tap(addPhone)
            waitForText(approvalTitle)
            verify()
        } finally {
            app.approvals.denyAll()
            runOnMainSync(activity::finishAndRemoveTask)
            waitUntil("adding did not end") { app.approvals.pending().isEmpty() }
            waitForIdleSync()
        }
    }

    private fun openReceptor() =
        targetContext.startActivity(requireNotNull(targetContext.packageManager.getLaunchIntentForPackage(targetContext.packageName)))

    private fun leaveReceptor() {
        uiAutomation.performGlobalAction(GLOBAL_ACTION_HOME)
        waitUntil("Receptor is still in front") { findRoot() == null }
        SystemClock.sleep(SETTLE_MS)
    }

    private fun goBack() {
        uiAutomation.performGlobalAction(GLOBAL_ACTION_BACK)
        waitUntil("the approval is still in front") { approvalTitle !in listTexts() && findRoot() != null }
        SystemClock.sleep(SETTLE_MS)
    }

    private fun tap(text: String) = waitUntil("nothing to tap called $text") {
        findRoot()?.let(::listNodes).orEmpty().firstOrNull { row -> row.isClickable && listNodes(row).any { it.text?.toString() == text } }
            ?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
    }

    private fun waitForText(text: String) = waitUntil("$text is not shown") { text in listTexts() }

    private fun waitUntil(problem: String, timeoutMs: Long = TIMEOUT_MS, isTrue: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!isTrue()) {
            check(SystemClock.uptimeMillis() < deadline) { "$problem, the screen says ${listTexts()}" }
            SystemClock.sleep(POLL_MS)
        }
    }

    private fun listTexts(): List<String> = findRoot()?.let(::listNodes).orEmpty().mapNotNull { it.text?.toString() }

    private fun findRoot(): AccessibilityNodeInfo? {
        uiAutomation.clearCache()
        return uiAutomation.rootInActiveWindow?.takeIf { it.packageName == targetContext.packageName }
    }

    private fun listNodes(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> =
        listOf(node) + (0 until node.childCount).mapNotNull(node::getChild).flatMap(::listNodes)

    private object OneOtherPhone : PhoneAdditions {
        override suspend fun list(): AgentPhonesReply<List<ConnectedAgent>> =
            AgentPhonesReply.Answered(listOf(ConnectedAgent(AGENT, "claude.ai", isSignedIn = true, listOf(ConnectedPhone("pixel", "Pixel", lastSeenAtMs = 1)))))

        override suspend fun start(agentId: String, replaces: String?): AgentPhonesReply<AdditionTicket> {
            val query = listOf(
                "client_id" to CLIENT, "redirect_uri" to REDIRECT, "response_type" to "code", "code_challenge_method" to "S256",
                "code_challenge" to sha256B64Url("v".repeat(64)), "state" to "5".repeat(32), "resource" to "$GATEWAY/mcp",
            ).joinToString("&") { (key, value) -> "$key=${URLEncoder.encode(value, "UTF-8")}" }
            val fields = parse("""{"ticket":"sealed","authorizeQuery":"$query","expiresAtMs":${System.currentTimeMillis() + 300_000}}""")
            return AgentPhonesReply.Answered(requireNotNull(AdditionTicket.parse(fields, GATEWAY)))
        }

        override suspend fun finish(agentId: String, ticket: String, location: String): AgentPhonesReply<String> = AgentPhonesReply.Answered("pixel-2")
    }

    private companion object {
        const val AGENT = "00000000000000000000000000000000"
        const val GATEWAY = "https://relay.example"
        const val CLIENT = "https://claude.ai/oauth/client.json"
        const val REDIRECT = "https://claude.ai/api/mcp/auth_callback"
        val METADATA = parse("""{"client_id":"$CLIENT","client_name":"Claude","redirect_uris":["$REDIRECT"],"token_endpoint_auth_method":"none"}""")
        const val TIMEOUT_MS = 10_000L
        const val SHORT_TIMEOUT_MS = 8_000L
        const val SETTLE_MS = 1_000L
        const val POLL_MS = 100L

        fun parse(json: String): JsonObject = ReceptorJson.parseToJsonElement(json).jsonObject
    }
}
