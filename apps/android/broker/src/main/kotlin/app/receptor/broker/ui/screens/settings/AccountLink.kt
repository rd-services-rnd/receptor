package app.receptor.broker.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.broker.ui.openUrl

internal enum class AccountLink(val label: Int, val url: String) {
    HELP(R.string.settings_section_help, "https://docs.receptor.sh"),
    PRIVACY(R.string.settings_privacy_policy, "https://receptor.sh/privacy"),
    TERMS(R.string.settings_terms, "https://receptor.sh/terms"),
    DELETE(R.string.settings_delete_account, "https://receptor.sh/account/delete"),
}

@Composable
internal fun AccountLinks(links: List<AccountLink>) {
    val context = LocalContext.current
    Group {
        links.forEach { link ->
            item { ListRow(stringResource(link.label)) { openUrl(context, link.url) } }
        }
    }
}
