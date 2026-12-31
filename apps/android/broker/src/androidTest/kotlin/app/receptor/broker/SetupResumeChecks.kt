package app.receptor.broker

import app.receptor.broker.storage.Db
import app.receptor.broker.storage.Prefs
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.features.Features
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.setup.PhoneLink
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupFacts
import receptor.core.setup.SetupPage
import receptor.core.setup.SetupPlace
import receptor.core.setup.UnfinishedSetup

object SetupResumeChecks {
    private val verifier = "v".repeat(43)
    private val connection = Connection("a", "", "ChatGPT", "", "", createdAt = 1, lastUsedAt = 1)
    private val grant = checkNotNull(GatewayGrant.parse("grant." + "0".repeat(64)))

    fun verify(db: Db) {
        fun reopen() = Prefs(db, { 0L }) { Features.BASE }
        fun findPage() = SetupFacts(reopen().findSetupPlace().attempt ?: SetupAttempt(), PhoneLink.SIGNED_OUT).page
        check(findPage() == SetupPage.QUESTION)
        reopen().changeSetupPlace { it.asking(FirstQuestion.RECENT_STEPS) }
        check(findPage() == SetupPage.CHOOSE_APP)
        reopen().changeSetupPlace { it.choosing(ConnectClient.CHATGPT) }
        check(findPage() == SetupPage.SIGN_IN)
        val chosen = reopen().findSetupPlace()
        for (signIn in listOf(GatewaySignIn.Started(verifier, 1), GatewaySignIn.None, GatewaySignIn.Granted(grant, verifier))) {
            reopen().gatewaySignIn = signIn
            check(reopen().findSetupPlace() == chosen) { "The chosen app was lost after $signIn" }
        }
        check(UnfinishedSetup.list(chosen, isSetUp = true, emptyList(), ready = null, isLinkOnline = false, nowMs = 0) == listOf(UnfinishedSetup.Connect(ConnectClient.CHATGPT)))
        reopen().changeSetupPlace(SetupPlace::puttingOff)
        check(reopen().findSetupPlace().findShown(isSetUp = false, emptyList()) == null)
        reopen().changeSetupPlace(SetupPlace::continuing)
        check(findPage() == SetupPage.SIGN_IN)
        reopen().changeSetupPlace { chosen.finishing(connection) }
        check(reopen().findSetupPlace().findQuestion(connection.id) == FirstQuestion.RECENT_STEPS)
        reopen().changeSetupPlace { it.forgettingQuestion(connection.id) }
        check(reopen().findSetupPlace() == SetupPlace())
        reopen().acceptTerms()
        check(!reopen().setupDone) { "Accepting the terms alone must not let the server start" }
    }
}
