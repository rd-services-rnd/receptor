package app.receptor.broker

import android.app.Instrumentation
import android.os.Bundle
import app.receptor.broker.approval.ApprovalHooks
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.findPendingQuestion
import app.receptor.broker.ui.screens.setup.connectAgent
import app.receptor.uikit.R as KitR
import app.receptor.uikit.check.DeviceCheckRun
import java.net.URLEncoder
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.agents.AdditionTicket
import receptor.core.agents.AgentPhonesReply
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.ConnectedPhone
import receptor.core.auth.MatchNumber
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.connection.HostedKind
import receptor.core.sha256B64Url
import receptor.server.hosted.PhoneAdditions

class OpenApprovalInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val driver = ReceptorDriver(this)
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
                driver.leave()
                driver.open()
                driver.waitForText(approvalTitle)
            }
        }
        run.check("closing an open approval leaves a way back to it") {
            withOpenApproval {
                goBack()
                driver.waitForText(review)
            }
        }
        run.check("a closed approval opens again only when asked") {
            withOpenApproval {
                goBack()
                driver.leave()
                driver.open()
                driver.waitForText(review)
                driver.settle()
                driver.tap(review)
                driver.waitForText(approvalTitle)
            }
        }
        run.check("a request cancelled from the page that asked says it was not added") {
            withOpenApproval {
                goBack()
                driver.tap(cancel)
                driver.waitForText(targetContext.getString(R.string.agent_phones_not_added))
                driver.waitForText(addPhone)
            }
        }
        run.check("another app's request is a card on the page being used, and never opens by itself") {
            val activity = driver.launch()
            try {
                runOnMainSync { connectAgent(app, activity.nav, ConnectClient.CLAUDE) }
                driver.waitForText(addPhone)
                app.scope.launch { app.approvals.signIn(buildSignIn("other", "ChatGPT")) }
                driver.waitForText(targetContext.getString(R.string.home_request_waiting, "ChatGPT"))
                driver.settle()
                check(cancel !in driver.listTexts()) { "Another app's request can be cancelled from this page" }
                driver.waitForText(addPhone)
            } finally {
                app.approvals.denyAll()
                driver.close(activity)
            }
        }
        run.check("asking again shows the new number in place of the old one") {
            val activity = driver.launch()
            try {
                val asked = List(2) { buildSignIn("claude-$it", "Claude") }
                asked.forEach { pending ->
                    app.scope.launch { app.approvals.signIn(pending) }
                    pending.match.choices.forEach(driver::waitForText)
                }
                check(app.approvals.pending().map { it.id } == listOf(asked.last().id)) { "The earlier request is still open" }
            } finally {
                app.approvals.denyAll()
                driver.close(activity)
            }
        }
        run.check("adding this phone never says to finish in a browser") {
            withOpenApproval {
                app.prefs.changeSetupPlace { it.asking(FirstQuestion.entries.first()) }
                app.changed()
                driver.settle()
                check(findPendingQuestion(app) != null) { "No question is waiting" }
                check(targetContext.getString(R.string.connect_finish_return_line) !in driver.listTexts()) { "There is nothing to finish in a browser" }
            }
        }
        run.check("an approval that ran out while Receptor was away says so on the page that asked") {
            replaceField(app, "approvals", Approvals(ApprovalHooks.forBroker(app, signInTimeoutMs = SHORT_TIMEOUT_MS)))
            withOpenApproval {
                driver.leave()
                driver.waitUntil("the request did not run out", SHORT_TIMEOUT_MS + ReceptorDriver.TIMEOUT_MS) { app.approvals.pending().isEmpty() }
                driver.open()
                driver.waitForText(targetContext.getString(R.string.approval_ran_out_addition))
                driver.waitForText(addPhone)
            }
        }
        run.finish()
    }

    private fun seed() {
        app.prefs.acceptTerms()
        app.prefs.hostedKind = HostedKind.GATEWAY
        app.prefs.gatewayUrl = GATEWAY
        app.prefs.hostedUrl = "$GATEWAY/mcp"
        replaceAgentPhones(app, OneOtherPhone, METADATA)
    }

    private fun buildSignIn(id: String, clientName: String) = PendingAuthorization(
        id, "client-$id", clientName, "https://app.example/callback", System.currentTimeMillis(), MatchNumber.build(app.ids), path = SignInPath.ReceptorAddress,
    )

    private fun withOpenApproval(verify: () -> Unit) {
        val activity = driver.launch()
        try {
            runOnMainSync { connectAgent(app, activity.nav, ConnectClient.CLAUDE) }
            driver.tap(addPhone)
            driver.waitForText(approvalTitle)
            verify()
        } finally {
            app.approvals.denyAll()
            driver.close(activity)
            driver.waitUntil("adding did not end") { app.approvals.pending().isEmpty() }
        }
    }

    private fun goBack() {
        driver.goBack()
        driver.waitUntil("the approval is still in front") { approvalTitle !in driver.listTexts() && driver.findRoot() != null }
        driver.settle()
    }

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
        const val SHORT_TIMEOUT_MS = 8_000L

        fun parse(json: String): JsonObject = ReceptorJson.parseToJsonElement(json).jsonObject
    }
}
