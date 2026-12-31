package app.receptor.broker

import app.receptor.broker.storage.Db
import app.receptor.broker.storage.Prefs
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.features.Features
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.setup.SetupPage
import receptor.core.setup.SetupPlace
import receptor.core.setup.UnfinishedSetup

object SetupResumeChecks {
    private val verifier = "v".repeat(43)
    private val grant = checkNotNull(GatewayGrant.parse("grant." + "0".repeat(64)))

    fun verify(db: Db) {
        fun reopen() = Prefs(db, { 0L }) { Features.BASE }
        fun findPage() = SetupPage.decide(reopen().findSetupPlace().attempt, isSignedIn = false)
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
        check(UnfinishedSetup.find(chosen.question, chosen.client, emptyList(), ready = null, nowMs = 0) == UnfinishedSetup.Connect(ConnectClient.CHATGPT))
        reopen().changeSetupPlace { SetupPlace().signingInFor(ConnectStep.Choose) }
        reopen().gatewaySignIn = GatewaySignIn.None
        check(reopen().findSetupPlace() == SetupPlace())
        reopen().changeSetupPlace { chosen }
        reopen().forgetFirstQuestion()
        check(reopen().findSetupPlace() == SetupPlace())
        reopen().acceptTerms()
        check(!reopen().setupDone) { "Accepting the terms alone must not let the server start" }
    }
}
