package app.receptor.broker.gallery

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.broker.notify.UsageNotice
import app.receptor.broker.notify.UsagePause
import app.receptor.broker.problems.StoppedConnection
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.screens.home.HomeLinkHeader
import app.receptor.broker.ui.screens.home.NeedsYou
import app.receptor.broker.ui.screens.home.buildActivityChangedCard
import app.receptor.broker.ui.screens.home.buildHomeLinkHeader
import app.receptor.broker.ui.screens.home.buildModuleBlockedCard
import app.receptor.broker.ui.screens.home.buildNeedsAccessCard
import app.receptor.broker.ui.screens.home.buildRequestChannelCard
import app.receptor.broker.ui.screens.home.buildUsageLimitCard
import app.receptor.broker.ui.screens.home.buildStoppedCard
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.BannerAction
import receptor.core.connection.HomeLinkStatus

internal fun listProblemPages(): List<GalleryPage> = listOf(
    GalleryPage("problem-outages") { OutageCards() },
    GalleryPage("problem-cards") { ProblemCards() },
)

@Composable
private fun Card(card: NeedsYou) = Banner(card.title, text = card.text, tone = card.tone, actions = card.actions)

@Composable
private fun OutageCards() = Board {
    val context = LocalContext.current
    val getText = context::getStringWithArgs
    val restart = BannerAction(stringResource(R.string.home_restart)) {}
    val header: HomeLinkHeader? = buildHomeLinkHeader(HomeLinkStatus.NotLinked, null) { id, _ -> context.getString(id) }
    header?.let { Banner(it.title, text = it.line, tone = it.tone, actions = listOf(BannerAction(stringResource(R.string.home_link_again)) {})) }
    Card(buildStoppedCard(StoppedConnection(didStart = true), getText, listOf(restart)))
    Card(buildUsageLimitCard(UsagePause("requests-per-day", UsageNotice("Receptor address paused until 10:00", "Daily limit reached.")), {}, getText))
}

@Composable
private fun ProblemCards() = Board {
    val getText = LocalContext.current::getStringWithArgs
    Card(buildModuleBlockedCard("Receptor Screen", {}, getText))
    Card(buildActivityChangedCard({}, {}, getText))
    Card(buildNeedsAccessCard("Location", {}, getText))
    Card(buildRequestChannelCard({}, getText))
}
