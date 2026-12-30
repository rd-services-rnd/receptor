package app.receptor.broker.ui.screens.setup

import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.material3.Text
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.page.DecisionPage
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.toSetupLine
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import receptor.core.connect.ConnectClient

@Composable
internal fun EverythingItCanDoPage(app: BrokerApp, tick: Long, onUp: (() -> Unit)?, onSetUp: () -> Unit) {
    val abilities = remember(tick) {
        val available = Abilities.listAvailable(app)
        Abilities.listOwnerOrder(app.features).filter { it.id in available }
    }
    SetupPage(stringResource(R.string.setup_everything_title), onUp, buttons = {
        FilledButton(stringResource(R.string.setup_everything_start), onSetUp, Modifier.fillMaxWidth())
    }) {
        Para(stringResource(R.string.setup_everything_off))
        Gap()
        Group {
            abilities.forEach { ability ->
                item { ListRow(stringResource(ability.title), subtitle = stringResource(toSetupLine(ability)), icon = ability.icon) }
            }
        }
    }
}

@Composable
internal fun WhichAppPage(onUp: (() -> Unit)?, onChoose: (ConnectClient) -> Unit, onAnother: () -> Unit) {
    DecisionPage(stringResource(R.string.setup_which_app_title), onUp, actions = {}) {
        Group {
            item { ListRow(ConnectClient.CLAUDE.displayName, onClick = { onChoose(ConnectClient.CLAUDE) }) }
            item {
                ListRow(ConnectClient.CHATGPT.displayName,
                    below = ConnectClient.CHATGPT.planNote?.let { { Text(it, style = ReceptorTheme.type.body) } },
                    onClick = { onChoose(ConnectClient.CHATGPT) })
            }
            item { ListRow(stringResource(R.string.setup_which_app_another), onClick = onAnother) }
            item {
                ListRow(stringResource(R.string.setup_which_app_none), subtitle = stringResource(R.string.setup_which_app_none_line),
                    onClick = { onChoose(ConnectClient.CLAUDE) })
            }
        }
    }
}

@Composable
internal fun WhereItRunsSheet(onDismiss: () -> Unit, onChoose: (ConnectClient) -> Unit, onThisPhone: () -> Unit) {
    Sheet(onDismiss) {
        SheetTitle(stringResource(R.string.setup_where_title))
        Gap(Dimens.labelGap)
        ListRow(stringResource(R.string.setup_where_web), subtitle = stringResource(R.string.setup_where_web_line), onClick = { onChoose(ConnectClient.OTHER) })
        ListRow(stringResource(R.string.setup_where_computer), subtitle = stringResource(R.string.setup_where_computer_line), onClick = { onChoose(ConnectClient.CLAUDE_CODE) })
        ListRow(stringResource(R.string.setup_where_phone), subtitle = stringResource(R.string.setup_where_phone_line), onClick = onThisPhone)
    }
}
