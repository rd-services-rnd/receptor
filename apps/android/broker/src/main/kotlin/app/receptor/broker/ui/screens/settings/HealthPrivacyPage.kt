package app.receptor.broker.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import app.receptor.broker.R
import app.receptor.uikit.page.FactList
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens

@Composable
internal fun HealthPrivacyPage(onClose: () -> Unit) = Page(stringResource(R.string.settings_about_data), onClose) {
    HEALTH_LEAD_LINES.forEach { Para(stringResource(it), top = Dimens.itemGap) }
    Gap(Dimens.section)
    FactList(ABOUT_DATA_LINES.map { AnnotatedString(stringResource(it)) })
    Gap(Dimens.section)
    AccountLinks(listOf(AccountLink.PRIVACY, AccountLink.TERMS))
}
