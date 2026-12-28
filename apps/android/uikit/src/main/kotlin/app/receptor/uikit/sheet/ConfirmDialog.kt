package app.receptor.uikit.sheet

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import app.receptor.uikit.R
import app.receptor.uikit.theme.ReceptorTheme

@Composable
fun ConfirmDialog(
    title: String?,
    text: String?,
    action: SheetAction?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String = stringResource(R.string.common_cancel),
    securePolicy: SecureFlagPolicy = SecureFlagPolicy.Inherit,
    notice: (@Composable () -> Unit)? = null,
) {
    val resumed = rememberResumeCount()
    val guard = remember(action, resumed) { SheetTapGuard() }
    val dismiss = @Composable { DialogButton(dismissText) { guard.cancel(onDismiss) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            if (action == null) dismiss()
            else DialogButton(action.text, action.kind.toColour(), action.isEnabled) { guard.tap(action, onDismiss) }
        },
        modifier = modifier,
        dismissButton = dismiss.takeIf { action != null },
        title = title?.let { { Text(it, modifier = Modifier.semantics { heading() }) } },
        text = if (text == null && notice == null) null else {
            {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    notice?.invoke()
                    text?.let { Text(it) }
                }
            }
        },
        containerColor = ReceptorTheme.colors.surface,
        properties = DialogProperties(securePolicy = securePolicy),
    )
}

@Composable
private fun SheetAction.Kind.toColour(): Color = when (this) {
    SheetAction.Kind.DESTRUCTIVE -> ReceptorTheme.colors.danger
    SheetAction.Kind.PLAIN, SheetAction.Kind.FINGERPRINT -> ReceptorTheme.colors.accent
}

@Composable
private fun DialogButton(text: String, colour: Color = ReceptorTheme.colors.accent, isEnabled: Boolean = true, onClick: () -> Unit) =
    TextButton(onClick, ButtonDefaults.shapes(), enabled = isEnabled, colors = ButtonDefaults.textButtonColors(contentColor = colour)) { Text(text) }
