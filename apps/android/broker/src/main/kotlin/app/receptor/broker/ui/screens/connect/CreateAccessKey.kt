package app.receptor.broker.ui.screens.connect

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.MutableState
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.RadioGroup
import app.receptor.uikit.page.RadioRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.runtime.Composable
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.SecureFlagPolicy
import app.receptor.broker.agents.AccessKeys
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*
import receptor.core.auth.AccessKey
import receptor.core.auth.ClientName
import receptor.core.connection.PublicOrigin
import receptor.core.policy.AgentMode

@Composable
internal fun rememberAccessKeySheets(origin: PublicOrigin?): AccessKeySheets {
    val isCreating = rememberSaveable(origin) { mutableStateOf(false) }
    return remember(origin) { AccessKeySheets(isCreating) }
}

internal class AccessKeySheets(isCreatingState: MutableState<Boolean>) {
    var isCreating by isCreatingState
    var issued by mutableStateOf<AccessKey?>(null)
    val isOpen: Boolean get() = isCreating || issued != null
}

@Composable
internal fun CreateAccessKey(app: BrokerApp, origin: PublicOrigin, sheets: AccessKeySheets) {
    val title = stringResource(R.string.key_create)
    val context = LocalContext.current
    val fingerprint = rememberFingerprint()
    QuietButton(title, { sheets.isCreating = true }, edge = QuietEdge.START)
    if (sheets.isCreating) {
        var name by rememberSaveable { mutableStateOf("") }
        var mode by rememberSaveable { mutableStateOf(AgentMode.READ_ONLY) }
        var lifetime by rememberSaveable { mutableStateOf(AccessKey.Lifetime.DEFAULT) }
        var failed by remember { mutableStateOf(false) }
        val label = ClientName.parse(name)
        val action = SheetAction(title, SheetAction.Kind.FINGERPRINT, dismissOnClick = false, isEnabled = label != null) {
            if (label != null) {
                val selected = mode
                val duration = lifetime
                fingerprint.ask(title, "$label · ${selected.label}") {
                    sheets.issued = AccessKeys.create(app, origin, label, selected, duration)
                    failed = sheets.issued == null
                    sheets.isCreating = failed
                }
            }
        }
        val warning = stringResource(R.string.key_warning)
        val note = if (failed) "$warning\n${stringResource(R.string.key_failed)}" else warning
        ConfirmSheet(title, action, onDismiss = { sheets.isCreating = false }, actionNote = note) {
            TextLine(name, { name = it.take(ClientName.LIMIT) }, stringResource(R.string.key_name))
            Gap(Dimens.itemGap)
            ModeRows({ it == mode }, { mode = it }, accepts = AccessKey::isModeAllowed)
            SectionLabel(stringResource(R.string.key_lifetime))
            RadioGroup {
                AccessKey.Lifetime.entries.forEach { choice ->
                    item { RadioRow(stringResource(R.string.key_days, choice.days), choice == lifetime, { lifetime = choice }) }
                }
            }
        }
    }
    sheets.issued?.let { key ->
        val copyKey = stringResource(R.string.key_copy)
        ConfirmSheet(
            key.connection.name,
            SheetAction(copyKey, SheetAction.Kind.PLAIN) { copy(context, copyKey, key.secret, isSensitive = true) },
            onDismiss = { sheets.issued = null },
            dismissText = stringResource(KitR.string.common_done),
            securePolicy = SecureFlagPolicy.SecureOn,
        ) {
            SheetLead(stringResource(R.string.key_once))
            Text(key.secret, modifier = Modifier.clearAndSetSemantics {}, style = ReceptorTheme.type.mono, color = ReceptorTheme.colors.text)
        }
    }
}
