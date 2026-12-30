package app.receptor.broker

import app.receptor.broker.storage.Db
import app.receptor.broker.storage.Prefs
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.features.Features
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.setup.SetupPlace
import receptor.core.setup.UnfinishedSetup

object SetupResumeChecks {
    private val verifier = "v".repeat(43)
    private val grant = checkNotNull(GatewayGrant.parse("grant." + "0".repeat(64)))

    fun verify(db: Db) {
        fun reopen() = Prefs(db, { 0L }) { Features.BASE }
        fun resume() = reopen().let { SetupPlace.resume(it.firstQuestion, it.connectingClient) }
        check(resume() == SetupPlace.Question)
        reopen().firstQuestion = FirstQuestion.RECENT_STEPS
        check(resume() == SetupPlace.WhichApp)
        reopen().signInReturn = ConnectStep.SetUpAddress(ConnectClient.CHATGPT)
        check(resume() == SetupPlace.SignIn(ConnectClient.CHATGPT))
        for (signIn in listOf(GatewaySignIn.Started(verifier, 1), GatewaySignIn.None, GatewaySignIn.Granted(grant, verifier))) {
            reopen().gatewaySignIn = signIn
            check(resume() == SetupPlace.SignIn(ConnectClient.CHATGPT)) { "The chosen app was lost after $signIn" }
        }
        val saved = reopen()
        check(UnfinishedSetup.find(saved.firstQuestion, saved.connectingClient, emptyList(), ready = null, nowMs = 0) == UnfinishedSetup.Connect(ConnectClient.CHATGPT))
        reopen().signInReturn = ConnectStep.Choose
        reopen().gatewaySignIn = GatewaySignIn.None
        check(reopen().signInReturn == null)
        reopen().signInReturn = ConnectStep.SetUpAddress(ConnectClient.CLAUDE)
        reopen().forgetFirstQuestion()
        check(reopen().firstQuestion == null && reopen().connectingClient == null)
    }
}
