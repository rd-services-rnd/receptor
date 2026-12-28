package app.receptor.broker.ui

import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Trailing
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.receptor.broker.apps.AppAccess

@Composable
internal fun AppAccessRows(isOn: (AppAccess) -> Boolean, onChange: (AppAccess, Boolean) -> Unit) {
    Group {
        AppAccess.entries.forEach { access ->
            item {
                ListRow(
                    stringResource(access.title),
                    enabled = access != AppAccess.UNASKED || isOn(AppAccess.ACT),
                    trailing = Trailing.Switch(isOn(access)) { onChange(access, it) },
                )
            }
        }
    }
}
