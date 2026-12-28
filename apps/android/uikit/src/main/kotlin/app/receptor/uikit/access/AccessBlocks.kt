package app.receptor.uikit.access

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.R
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Para
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.Step
import app.receptor.uikit.page.Steps
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme

data class AccessRow(val name: String, val value: String)

@Composable
fun toAccessValue(isOn: Boolean): String = stringResource(if (isOn) R.string.access_on else R.string.access_not_yet)

@Composable
fun AccessRows(rows: List<AccessRow>) {
    SectionLabel(stringResource(R.string.access_heading))
    Group { rows.forEach { row -> item { ListRow(row.name, value = row.value) } } }
}

@Composable
fun restrictedSettingsStep(): String = stringResource(R.string.access_restricted_step)

@Composable
fun RefusedAccess(steps: List<String>, onOpenAppInfo: () -> Unit, onAskAgain: () -> Unit) {
    SectionLabel(stringResource(R.string.access_refused))
    Card { if (steps.size == 1) Para(steps.single()) else Steps(steps.map { Step(it) }) }
    Gap()
    ButtonStack {
        FilledButton(stringResource(R.string.access_open_app_info), onOpenAppInfo, Modifier.fillMaxWidth())
        OutlinedButton(stringResource(R.string.common_try_again), onAskAgain, Modifier.fillMaxWidth())
    }
}

@Composable
fun SettingsPageFailure(page: SettingsPage) {
    if (page.hasFailed) Para(stringResource(R.string.access_settings_failed), top = Dimens.labelGap, color = ReceptorTheme.colors.danger)
}
