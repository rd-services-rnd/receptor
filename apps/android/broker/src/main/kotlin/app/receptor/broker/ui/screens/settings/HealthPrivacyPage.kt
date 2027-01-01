package app.receptor.broker.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens

internal val HEALTH_PRIVACY_LINES = listOf(R.string.privacy_health_choice, R.string.privacy_health_sent, R.string.privacy_health_use)

@Composable
internal fun HealthPrivacyPage(onClose: () -> Unit) = Page(stringResource(R.string.privacy_health_title), onClose) {
    HEALTH_PRIVACY_LINES.forEach { Para(stringResource(it), top = Dimens.itemGap) }
    Gap(Dimens.section)
    AccountLinks(listOf(AccountLink.PRIVACY, AccountLink.TERMS))
}
