package app.receptor.broker.ui.screens.agent

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.ownerDid
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.theme.Dimens
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection

@Composable
internal fun RenameSheet(app: BrokerApp, connection: Connection, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf(connection.name) }
    val name = typed.trim()
    val save = SheetAction(stringResource(R.string.connections_save), SheetAction.Kind.PLAIN, dismissOnClick = true, isEnabled = name.isNotEmpty()) {
        if (name != connection.name && app.auth.update(connection.id) { it.copy(name = name) } != null) {
            app.ownerDid(AuditAction.CONNECTION_RENAME, "${connection.name} to $name")
        }
    }
    ConfirmSheet(stringResource(R.string.connections_rename), save, onDismiss) {
        TextLine(typed, { typed = it }, stringResource(R.string.connections_name), Modifier.padding(top = Dimens.itemGap), onDone = {
            if (save.isEnabled) {
                onDismiss()
                save.onClick()
            }
        })
    }
}
