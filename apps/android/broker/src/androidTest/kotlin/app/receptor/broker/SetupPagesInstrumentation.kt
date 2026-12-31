package app.receptor.broker

import android.app.Instrumentation
import android.os.Bundle
import app.receptor.uikit.check.DeviceCheckRun
import receptor.core.connect.ConnectClient
import receptor.core.connection.HostedKind
import receptor.core.policy.PausedBy
import receptor.core.prefs.SetupStep

class SetupPagesInstrumentation : Instrumentation() {
    private val run = DeviceCheckRun(this)
    private val driver = ReceptorDriver(this)
    private val app by lazy { targetContext.applicationContext as BrokerApp }
    private val question by lazy { targetContext.getString(R.string.setup_question_title) }
    private val whichApp by lazy { targetContext.getString(R.string.setup_which_app_title) }
    private val signIn by lazy { targetContext.getString(R.string.setup_sign_in_title, ConnectClient.CLAUDE.agentName) }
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
        app.connectionHost.stop()
        run.finish()
    }

    private fun chooseClaude() {
        tap(R.string.setup_help_me_choose)
        driver.waitForText(whichApp)
        driver.settle()
        driver.tap(ConnectClient.CLAUDE.displayName)
        driver.waitForText(signIn)
    }

    private fun tap(text: Int) {
        driver.tap(targetContext.getString(text))
        driver.settle()
    }

    private fun withReceptor(verify: () -> Unit) {
        val activity = driver.launch()
        try {
            verify()
        } finally {
            driver.close(activity)
        }
    }

    private companion object {
        const val GATEWAY = "https://relay.example"
    }
}
