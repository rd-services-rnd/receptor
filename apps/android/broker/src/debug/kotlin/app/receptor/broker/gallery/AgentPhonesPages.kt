package app.receptor.broker.gallery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.receptor.broker.approval.Approvals
import app.receptor.broker.ui.screens.connect.AddInAgents
import app.receptor.broker.ui.screens.connect.AgentPhonesActions
import app.receptor.broker.ui.screens.connect.AnotherPhone
import app.receptor.broker.ui.screens.connect.CheckFailed
import app.receptor.broker.ui.screens.connect.CheckingPhones
import app.receptor.broker.ui.screens.connect.ChooseInAgents
import app.receptor.broker.ui.screens.connect.MaybeOneOfPhones
import app.receptor.broker.ui.screens.connect.MaybeSamePhone
import app.receptor.broker.ui.screens.connect.NotConnected
import app.receptor.broker.ui.screens.connect.NotOnAccount
import app.receptor.broker.ui.screens.connect.SeveralPhones
import app.receptor.broker.ui.screens.connect.WaitingForAnswer
import app.receptor.broker.ui.screens.connect.WaitingForPhone
import app.receptor.broker.ui.screens.connect.WhichPhone
import app.receptor.uikit.page.LocalPageNotice
import receptor.core.agents.AdditionProgress
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.ConnectedPhone
import receptor.core.agents.PhoneAddition
import receptor.core.connect.ConnectClient
import receptor.core.connect.SetupEnding

private const val LAST_SEEN_MS = 1_797_061_320_000L
private const val CLAUDE = "Claude"

private val pixel = ConnectedPhone("pixel", "Pixel", LAST_SEEN_MS)
private val work = ConnectedPhone("work-phone", "Work phone", LAST_SEEN_MS, mayBeReplaced = true)
private val iphone = ConnectedPhone("iphone", "iPhone", LAST_SEEN_MS, mayBeReplaced = true)
private val unseen = ConnectedPhone("pixel-2", "Pixel", lastSeenAtMs = null)

internal fun listAgentPhonesPages(): List<GalleryPage> = listOf(
    GalleryPage("add-phone-checking") { CheckingPhones(CLAUDE) {} },
    GalleryPage("add-phone-check-failed") { CheckFailed(buildActions()) },
    GalleryPage("add-phone-choose-in-agents") { ChooseInAgents(buildActions()) },
    GalleryPage("add-phone-not-on-account") { NotOnAccount(buildActions()) {} },
    GalleryPage("add-phone-in-agents") { AddInAgents(buildActions()) },
    GalleryPage("add-phone-waiting") { WaitingForPhone(buildAgent(), buildActions()) },
    GalleryPage("add-phone-same") { MaybeSamePhone(buildAgent(pixel), pixel, pixel.name, buildActions()) },
    GalleryPage("add-phone-another") { AnotherPhone(buildAgent(pixel), pixel, iphone.name, buildActions()) },
    GalleryPage("add-phone-own-name") { MaybeSamePhone(buildAgent(work), work, pixel.name, buildActions()) },
    GalleryPage("add-phone-another-adding") { AnotherPhone(buildAgent(pixel), pixel, pixel.name, buildActions(AdditionProgress.Working)) },
    GalleryPage("add-phone-waiting-for-answer") {
        CompositionLocalProvider(LocalPageNotice provides { WaitingForAnswer(addThisPhone, canCancel = true) }) {
            AnotherPhone(buildAgent(pixel), pixel, pixel.name, buildActions(AdditionProgress.Working, isAsking = true))
        }
    },
    GalleryPage("add-phone-ran-out") { AnotherPhone(buildAgent(pixel), pixel, pixel.name, buildActions(AdditionProgress.Ended(SetupEnding.RAN_OUT))) },
    GalleryPage("add-phone-refused") { AnotherPhone(buildAgent(pixel), pixel, pixel.name, buildActions(AdditionProgress.Ended(SetupEnding.REFUSED))) },
    GalleryPage("connect-ran-out") { NotConnected(SetupEnding.RAN_OUT, CLAUDE, startsIn = null, onTryAgain = {}, onHome = {}) },
    GalleryPage("connect-refused") { NotConnected(SetupEnding.REFUSED, "ChatGPT", startsIn = ConnectClient.CHATGPT, onTryAgain = {}, onHome = {}) },
    GalleryPage("connect-wrong-number") { NotConnected(SetupEnding.WRONG_NUMBER, CLAUDE, startsIn = null, onTryAgain = {}, onHome = {}) },
    GalleryPage("add-phone-several") { SeveralPhones(buildAgent(pixel, iphone), buildActions(AdditionProgress.Failed(AdditionProgress.Problem.FULL))) },
    GalleryPage("add-phone-used-before") { MaybeOneOfPhones(buildAgent(pixel, work, iphone), listOf(work, iphone), buildActions()) },
    GalleryPage("add-phone-which") { WhichPhone(buildAgent(pixel, iphone, unseen), buildActions()) {} },
)

private fun buildAgent(vararg phones: ConnectedPhone) = ConnectedAgent("gallery", "claude.ai", isSignedIn = true, phones.toList())

private val addThisPhone = Approvals.Request(
    "gallery-add", Approvals.Kind.SIGN_IN, connectionId = "", CLAUDE, title = "Add this phone?", band = null, description = null,
    action = "", provenance = null, why = null, timeoutMs = Approvals.SIGN_IN_TIMEOUT_MS, addition = PhoneAddition(CLAUDE),
)

private fun buildActions(progress: AdditionProgress = AdditionProgress.Idle, isAsking: Boolean = false) = AgentPhonesActions(CLAUDE, progress, isAsking)
