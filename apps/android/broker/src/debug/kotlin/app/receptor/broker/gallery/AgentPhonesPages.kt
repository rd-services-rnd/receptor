package app.receptor.broker.gallery

import androidx.compose.runtime.Composable
import app.receptor.broker.ui.screens.connect.AddInAgents
import app.receptor.broker.ui.screens.connect.AgentPhonesActions
import app.receptor.broker.ui.screens.connect.AnotherPhone
import app.receptor.broker.ui.screens.connect.CheckFailed
import app.receptor.broker.ui.screens.connect.CheckingPhones
import app.receptor.broker.ui.screens.connect.ChooseInAgents
import app.receptor.broker.ui.screens.connect.MaybeSamePhone
import app.receptor.broker.ui.screens.connect.NotOnAccount
import app.receptor.broker.ui.screens.connect.SeveralPhones
import app.receptor.broker.ui.screens.connect.WaitingForPhone
import app.receptor.broker.ui.screens.connect.WhichPhone
import receptor.core.agents.AdditionProgress
import receptor.core.agents.ConnectedAgent
import receptor.core.agents.ConnectedPhone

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
    GalleryPage("add-phone-in-agents") { AddInAgents(buildActions()) {} },
    GalleryPage("add-phone-waiting") { WaitingForPhone(buildAgent(), buildActions()) },
    GalleryPage("add-phone-same") { MaybeSamePhone(buildAgent(pixel), pixel, pixel.name, buildActions()) },
    GalleryPage("add-phone-another") { AnotherPhone(buildAgent(pixel), pixel, iphone.name, buildActions()) },
    GalleryPage("add-phone-own-name") { MaybeSamePhone(buildAgent(work), work, pixel.name, buildActions()) },
    GalleryPage("add-phone-another-adding") { AnotherPhone(buildAgent(pixel), pixel, pixel.name, buildActions(AdditionProgress.Working)) },
    GalleryPage("add-phone-several") { SeveralPhones(buildAgent(pixel, iphone), replacesFirst = true, buildActions(AdditionProgress.Failed(AdditionProgress.Problem.FULL))) },
    GalleryPage("add-phone-which") { WhichPhone(buildAgent(pixel, iphone, unseen), buildActions()) {} },
)

private fun buildAgent(vararg phones: ConnectedPhone) = ConnectedAgent("gallery", "claude.ai", isSignedIn = true, phones.toList())

private fun buildActions(progress: AdditionProgress = AdditionProgress.Idle) = AgentPhonesActions(CLAUDE, progress)
