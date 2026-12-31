package app.receptor.broker.gallery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.receptor.broker.BrokerApp
import app.receptor.broker.ui.Nav
import app.receptor.broker.ui.screens.connect.AskedQuestion
import app.receptor.broker.ui.screens.setup.ConfirmAccountPage
import app.receptor.broker.ui.screens.setup.EverythingItCanDoPage
import app.receptor.broker.ui.screens.setup.OfferFinishLater
import app.receptor.broker.ui.screens.setup.SetupStopPage
import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.connect.QuestionStep
import receptor.core.connect.SignInCollection
import receptor.core.gateway.GatewayAccount
import receptor.core.gateway.GatewayGrant
import receptor.core.gateway.GatewaySignIn
import receptor.core.setup.PhoneLink
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupFacts
import receptor.core.setup.SetupSignIn

private val asked = SetupAttempt().asking(FirstQuestion.SCREEN_TIME)
private val chosen = asked.choosing(ConnectClient.CLAUDE, isAlreadyAdded = false)
private val confirming = GatewaySignIn.Confirming(
    checkNotNull(GatewayGrant.parse("sample." + "0".repeat(64))), verifier = "",
    checkNotNull(GatewayAccount.parse("someone.with-a-long-name@mail.example.com")), startedAtMs = 0, receivedAtMs = 0,
)
private val claude = Connection("gallery", "", "Claude", "", "", createdAt = 1, lastUsedAt = 1, path = SignInPath.ReceptorAddress)
private val onComputer = chosen.connecting(ConnectStep.AddClient(ConnectClient.CLAUDE, isOnComputer = true))
private val withoutAccount = chosen.goingBy(ConnectStep.OtherWays)

internal fun listSetupPages(): List<GalleryPage> = listOf(
    GalleryPage("setup-everything") { EverythingItCanDoPage(BrokerApp.of(LocalContext.current), tick = 0) {} },
    buildSetupPage("choose-app", SetupFacts(asked, PhoneLink.SIGNED_OUT)),
    buildSetupPage("paused", SetupFacts(chosen, PhoneLink.SIGNED_OUT, isPaused = true)),
    buildSetupPage("sign-in", SetupFacts(chosen, PhoneLink.SIGNED_OUT)),
    buildSetupPage("sign-in-first", SetupFacts(SetupAttempt().signingInFirst(shown = null), PhoneLink.SIGNED_OUT)),
    GalleryPage("setup-link") {
        OfferFinishLater({}) { ConfirmAccountPage(BrokerApp.of(LocalContext.current), confirming, ownServerHost = null, onUp = {}) }
    },
    buildSetupPage("terms", SetupFacts(withoutAccount, PhoneLink.SIGNED_OUT, needsTerms = true)),
    buildSetupPage("other-ways", SetupFacts(withoutAccount, PhoneLink.SIGNED_OUT)),
    buildSetupPage("web-address", SetupFacts(withoutAccount.goingBy(ConnectStep.WebAddress), PhoneLink.SIGNED_OUT)),
    buildSetupPage("give-access", SetupFacts(chosen, PhoneLink.READY, needsAccess = true)),
    buildSetupPage("notifications", SetupFacts(chosen, PhoneLink.READY, areNoticesUndecided = true)),
    buildSetupPage("finish", buildSignedIn(chosen, SignInCollection.WAITING)),
    buildSetupPage("finish-on-computer", buildSignedIn(onComputer, SignInCollection.WAITING)),
    buildSetupPage("finish-elsewhere", buildSignedIn(chosen.choosing(ConnectClient.CHATGPT, isAlreadyAdded = false), SignInCollection.WAITING, claude.copy(clientName = "ChatGPT", name = "ChatGPT"))),
    buildSetupPage("not-finished", buildSignedIn(chosen, SignInCollection.MISSED)),
    buildSetupPage("connected", buildSignedIn(chosen, SignInCollection.COLLECTED)),
    buildSetupPage("approved", buildSignedIn(chosen, SignInCollection.UNREPORTED)),
)

private fun buildSignedIn(attempt: SetupAttempt, collection: SignInCollection, connection: Connection = claude) =
    SetupFacts(attempt, PhoneLink.READY, signIn = SetupSignIn(connection, collection))

private fun buildSetupPage(name: String, facts: SetupFacts) = GalleryPage("setup-$name") { SetupPageOf(facts) }

@Composable
internal fun SetupPageOf(facts: SetupFacts) {
    val nav = remember { Nav() }
    val question = AskedQuestion(facts.attempt.question, QuestionStep.GIVE_ACCESS, visit = 0) {}
    OfferFinishLater({}.takeIf { facts.page.canFinishLater }) {
        SetupStopPage(BrokerApp.of(LocalContext.current), nav, facts, question, tick = 0, onUp = {}, onSeeEverything = {}, change = {})
    }
}
