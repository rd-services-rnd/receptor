package app.receptor.broker

import android.app.Instrumentation
import android.os.Bundle
import app.receptor.broker.storage.SqlOAuthStore
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.setup.connectAgent
import app.receptor.broker.ui.screens.setup.reconnect
import app.receptor.uikit.check.DeviceCheckRun
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.auth.TokenRecord
import receptor.core.connect.ConnectClient
import receptor.core.connection.HostedKind
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.PausedBy
import receptor.core.prefs.SetupStep

class SetupPagesInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val driver = ReceptorDriver(this)
    private val app by lazy { targetContext.applicationContext as BrokerApp }
    private val question by lazy { targetContext.getString(R.string.setup_question_title) }
    private val whichApp by lazy { targetContext.getString(R.string.setup_which_app_title) }
    private val signIn by lazy { targetContext.getString(R.string.setup_sign_in_title, ConnectClient.CLAUDE.agentName) }
    private val addToChatGpt by lazy { targetContext.getString(R.string.connect_add_to, ConnectClient.CHATGPT.displayName) }
    private val store by lazy { SqlOAuthStore(app.db, app.sandboxes) }
    private val claude = Connection("claude", "claude", "Claude", redirectUri = "", grant = "grant", createdAt = 1, lastUsedAt = 2, path = SignInPath.ReceptorAddress)
    private val granted = GatewaySignIn.Granted(checkNotNull(GatewayGrant.parse("sample." + "0".repeat(64))), "v".repeat(43))
    private val otherWays by lazy { targetContext.getString(R.string.connect_other_ways) }
    private val continueSetup by lazy { targetContext.getString(R.string.home_continue) }

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        waitForIdleSync()
        run.check("signing in from the first page is one page back from the question") {
            withReceptor {
                tap(R.string.setup_sign_in)
                driver.waitForText(targetContext.getString(R.string.connect_gateway_sign_in))
                driver.goBack()
                driver.waitForText(question)
            }
        }
        run.check("closing Receptor part-way opens the same page again") {
            withReceptor {
                chooseClaude()
            }
            withReceptor { driver.waitForText(signIn) }
        }
        run.check("Finish later goes Home, and Continue comes back to the same page") {
            withReceptor {
                driver.waitForText(signIn)
                tap(R.string.setup_finish_later)
                driver.waitForText(targetContext.getString(R.string.home_finish_connecting, ConnectClient.CLAUDE.agentName))
                driver.settle()
                driver.tap(continueSetup)
                driver.waitForText(signIn)
            }
        }
        run.check("Back undoes one choice at a time and ends on Home when Home opened it") {
            withReceptor {
                driver.waitForText(signIn)
                driver.goBack()
                driver.waitForText(whichApp)
                driver.goBack()
                driver.waitForText(question)
                driver.goBack()
                driver.waitForText(continueSetup)
            }
            withReceptor { driver.waitForText(continueSetup) }
        }
        run.check("a paused phone says so and offers to resume") {
            app.pause(PausedBy.HERE)
            withReceptor {
                driver.tap(continueSetup)
                tap(R.string.setup_help_me_choose)
                driver.tap(ConnectClient.CLAUDE.displayName)
                driver.waitForText(targetContext.getString(R.string.notify_status_title_paused))
                tap(R.string.connections_resume)
                driver.waitForText(signIn)
            }
        }
        run.check("continuing without an account comes back to its own page, and Back undoes one choice at a time") {
            withReceptor {
                driver.waitForText(signIn)
                tap(R.string.setup_without_account)
                driver.waitForText(targetContext.getString(R.string.setup_consent_without_account))
                driver.goBack()
                driver.waitForText(signIn)
                tap(R.string.setup_without_account)
                tap(R.string.setup_continue)
                driver.waitForText(otherWays)
            }
            withReceptor {
                driver.waitForText(otherWays)
                tap(R.string.web_title)
                driver.waitForText(targetContext.getString(R.string.web_leads_here))
            }
            withReceptor {
                driver.waitForText(targetContext.getString(R.string.web_leads_here))
                driver.goBack()
                driver.waitForText(otherWays)
                driver.goBack()
                driver.waitForText(signIn)
            }
        }
        run.check("an account link left for ten minutes goes back to signing in and says it took too long") {
            app.prefs.acceptTerms()
            val now = System.currentTimeMillis()
            app.prefs.gatewaySignIn = GatewaySignIn.Confirming(
                checkNotNull(GatewayGrant.parse("sample." + "0".repeat(64))), "v".repeat(43), checkNotNull(GatewayAccount.parse("someone@example.com")),
                startedAtMs = now - GatewaySignIn.CONFIRM_WINDOW_MS, receivedAtMs = now - GatewaySignIn.CONFIRM_WINDOW_MS + LINK_LEFT_MS,
            )
            withReceptor {
                driver.waitForText(targetContext.getString(R.string.connect_gateway_confirm))
                driver.waitForText(targetContext.getString(R.string.connect_gateway_sign_in_expired))
                driver.waitForText(signIn)
            }
            app.prefs.gatewaySignIn = GatewaySignIn.None
        }
        run.check("going on without an account drops an account link that never finished") {
            app.prefs.acceptTerms()
            app.prefs.hostedKind = HostedKind.GATEWAY
            app.prefs.gatewayUrl = GATEWAY
            app.prefs.gatewayAccount = GatewayAccount.parse("someone@example.com")
            app.prefs.gatewaySignIn = granted
            withReceptor {
                driver.goBack()
                tap(R.string.setup_which_app_another)
                tap(R.string.setup_where_phone)
                driver.waitUntil("The account link was kept") { app.prefs.gatewaySignIn == GatewaySignIn.None }
                check(app.prefs.parseHostedKind() == HostedKind.Off && app.prefs.gatewayAccount == null) { "The phone would still link by itself" }
                driver.goBack()
                driver.waitForText(targetContext.getString(R.string.setup_where_title))
                driver.goBack()
                driver.tap(ConnectClient.CLAUDE.displayName)
                driver.waitForText(signIn)
            }
        }
        run.check("Use a computer is undone by Back") {
            app.prefs.acceptTerms()
            app.prefs.skipStep(SetupStep.NOTIFICATIONS)
            app.prefs.hostedKind = HostedKind.GATEWAY
            app.prefs.gatewayUrl = GATEWAY
            app.prefs.hostedUrl = "$GATEWAY/mcp"
            replaceAgentPhones(app, NoConnectedAgents)
            withReceptor {
                tap(R.string.connect_use_computer)
                driver.waitForText(targetContext.getString(R.string.connect_add_on_computer))
                driver.goBack()
                driver.waitForText(targetContext.getString(R.string.connect_use_computer))
            }
        }
        run.check("a phone that is already linked keeps its account link") {
            app.prefs.gatewaySignIn = granted
            app.shell.dropUnfinishedLink()
            check(app.prefs.gatewaySignIn == granted && app.prefs.parseHostedKind() is HostedKind.Gateway) { "The account link was dropped" }
            app.prefs.gatewaySignIn = GatewaySignIn.None
        }
        run.check("another AI app keeps its own place, and Back leaves nothing to finish") {
            connect(claude)
            withReceptor { activity ->
                waitForHome(activity)
                runOnMainSync { connectAgent(app, activity.nav) }
                driver.tap(ConnectClient.CHATGPT.displayName)
                driver.waitForText(addToChatGpt)
            }
            withReceptor { activity ->
                driver.waitForText(addToChatGpt)
                driver.goBack()
                driver.waitForText(whichApp)
                driver.goBack()
                waitForHome(activity)
            }
            check(app.prefs.findSetupPlace().attempt == null) { "Another app was left to finish" }
        }
        run.check("Finish later keeps another AI app on Home") {
            withReceptor { activity ->
                runOnMainSync { connectAgent(app, activity.nav, ConnectClient.CHATGPT) }
                tap(R.string.setup_finish_later)
                driver.waitForText(targetContext.getString(R.string.home_finish_connecting, ConnectClient.CHATGPT.agentName))
                driver.tap(continueSetup)
                driver.waitForText(addToChatGpt)
                driver.goBack()
                driver.goBack()
                waitForHome(activity)
            }
        }
        run.check("reconnecting opens that app's steps, and Back returns to where it was opened") {
            withReceptor { activity ->
                runOnMainSync { reconnect(app, activity.nav, claude) }
                driver.waitForText(targetContext.getString(R.string.agent_reconnect_title, ConnectClient.CLAUDE.agentName))
                driver.goBack()
                waitForHome(activity)
            }
            check(app.prefs.findSetupPlace().attempt == null) { "The reconnect was left to finish" }
        }
        run.check("reconnecting an app without steps of its own says the app's own name") {
            val helper = claude.copy(id = "helper", clientName = "Garden helper", name = "Garden helper")
            withReceptor { activity ->
                runOnMainSync {
                    connect(helper)
                    reconnect(app, activity.nav, helper)
                }
                driver.waitForText(targetContext.getString(R.string.agent_reconnect_title, helper.name))
                driver.waitForText(ConnectClient.OTHER.reconnectSteps.toLines(helper.name).single())
                driver.waitForText(targetContext.getString(R.string.connect_not_listed))
            }
        }
        run.check("an approved app says where to finish, also after Receptor was closed, and is connected only once it has its sign-in") {
            val chatGpt = claude.copy(id = "chatgpt", clientName = "ChatGPT", name = "ChatGPT", lastUsedAt = 0)
            val finish = targetContext.getString(R.string.connect_finish_elsewhere, ConnectClient.CHATGPT.agentName)
            withReceptor { activity ->
                runOnMainSync { connectAgent(app, activity.nav, ConnectClient.CHATGPT) }
                driver.waitForText(addToChatGpt)
                connect(chatGpt.copy(createdAt = System.currentTimeMillis()))
                driver.waitForText(finish)
            }
            withReceptor { activity ->
                driver.waitForText(finish)
                tap(R.string.setup_finish_later)
                driver.waitForText(targetContext.getString(R.string.home_finish_connecting, ConnectClient.CHATGPT.agentName))
                driver.tap(continueSetup)
                driver.waitForText(finish)
                store.markCollected(chatGpt.id, System.currentTimeMillis() + 1)
                app.changed()
                driver.waitForText(targetContext.getString(R.string.connect_is_connected, chatGpt.name))
                app.agentPauses.pause(chatGpt.id)
                driver.waitForText(targetContext.getString(R.string.notify_agent_paused_title, chatGpt.name))
                app.agentPauses.resumeFromOwner(chatGpt.id)
                app.pause(PausedBy.HERE)
                driver.waitForText(targetContext.getString(R.string.notify_status_title_paused))
                tap(R.string.connections_resume)
                tap(R.string.connect_done)
                waitForHome(activity)
            }
            check(app.prefs.findSetupPlace().attempt == null) { "The connected app was left to finish" }
            store.deleteConnection(chatGpt.id)
        }
        store.deleteConnection(claude.id)
        app.connectionHost.stop()
        run.finish()
    }

    private fun connect(connection: Connection) {
        store.putConnection(connection)
        store.putToken(TokenRecord("token-${connection.id}", TokenRecord.Kind.REFRESH, connection.id, resource = "", expiresAt = Long.MAX_VALUE))
        check(app.prefs.saveAgent(connection.id, AgentRecord.build(AgentMode.READ_ONLY)))
        app.changed()
    }

    private fun chooseClaude() {
        tap(R.string.setup_help_me_choose)
        driver.waitForText(whichApp)
        driver.settle()
        driver.tap(ConnectClient.CLAUDE.displayName)
        driver.waitForText(signIn)
    }

    private fun waitForHome(activity: MainActivity) = driver.waitUntil("Home did not open") { activity.nav.current == Route.Home }

    private fun tap(text: Int) {
        driver.tap(targetContext.getString(text))
        driver.settle()
    }

    private fun withReceptor(verify: (MainActivity) -> Unit) {
        val activity = driver.launch()
        try {
            verify(activity)
        } finally {
            driver.close(activity)
        }
    }

    private companion object {
        const val GATEWAY = "https://relay.example"
        const val LINK_LEFT_MS = 10_000L
    }
}
