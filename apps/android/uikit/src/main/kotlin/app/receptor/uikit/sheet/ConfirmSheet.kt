package app.receptor.uikit.sheet

import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.FieldList
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.SecureFlagPolicy
import app.receptor.uikit.R

class SheetAction(val text: String, val kind: Kind, val dismissOnClick: Boolean, val isEnabled: Boolean, val onClick: () -> Unit) {
    constructor(text: String, kind: Kind, onClick: () -> Unit) : this(text, kind, dismissOnClick = true, isEnabled = true, onClick = onClick)

    enum class Kind { PLAIN, FINGERPRINT, DESTRUCTIVE }
}

class SheetTapGuard {
    private var isAnswered = false
    private var hasRunKeepingOpen = false

    fun tap(action: SheetAction, onDismiss: () -> Unit) = when {
        action.dismissOnClick -> confirm(onDismiss, action.onClick)
        action.kind == SheetAction.Kind.FINGERPRINT -> keepOpenAndAsk(action.onClick)
        else -> keepOpenAndRun(action.onClick)
    }

    fun cancel(onDismiss: () -> Unit) = answerOnce(onDismiss)

    fun confirm(onDismiss: () -> Unit, onAction: () -> Unit) = answerOnce {
        onDismiss()
        onAction()
    }

    fun keepOpenAndRun(onAction: () -> Unit) {
        if (isAnswered || hasRunKeepingOpen) return
        hasRunKeepingOpen = true
        onAction()
    }

    fun keepOpenAndAsk(onAsk: () -> Unit) {
        if (isAnswered) return
        onAsk()
    }

    private fun answerOnce(block: () -> Unit) {
        if (isAnswered) return
        isAnswered = true
        block()
    }
}

@Composable
fun ConfirmSheet(
    title: String?,
    action: SheetAction?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    dismissText: String = stringResource(R.string.common_cancel),
    hasOwnScroll: Boolean = false,
    actionNote: String? = null,
    securePolicy: SecureFlagPolicy = SecureFlagPolicy.Inherit,
    isDismissible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val resumed = rememberResumeCount()
    val guard = remember(action, resumed) { SheetTapGuard() }
    Sheet(onDismiss, modifier, securePolicy = securePolicy, isDismissible = isDismissible) {
        if (title != null) SheetTitle(title, Modifier.padding(horizontal = Dimens.unit))
        val scroll = if (hasOwnScroll) Modifier else Modifier.verticalScroll(rememberScrollState())
        Column(Modifier.weight(1f, fill = false).then(scroll)) { content() }
        if (actionNote != null) {
            Gap(Dimens.inset)
            Para(actionNote, quiet = true)
            Gap(Dimens.stackGap)
        } else {
            Gap(Dimens.section)
        }
        ButtonStack {
            action?.let {
                SheetActionButton(it) { guard.tap(it, onDismiss) }
            }
            OutlinedButton(dismissText, { guard.cancel(onDismiss) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SheetActionButton(action: SheetAction, run: () -> Unit) {
    when (action.kind) {
        SheetAction.Kind.PLAIN -> FilledButton(action.text, run, Modifier.fillMaxWidth(), enabled = action.isEnabled)
        SheetAction.Kind.FINGERPRINT -> FilledButton(action.text, run, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, enabled = action.isEnabled)
        SheetAction.Kind.DESTRUCTIVE -> DestructiveButton(action.text, run, Modifier.fillMaxWidth(), enabled = action.isEnabled)
    }
}

@Composable
fun SheetTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text, modifier = modifier.semantics { heading() })
}

@Composable
fun SheetLead(text: String) {
    Para(text, quiet = true, top = Dimens.unit)
}

@Composable
fun SheetWarning(title: String, text: String? = null) {
    val c = ReceptorTheme.colors
    Row(Modifier.fillMaxWidth().padding(horizontal = Dimens.unit), horizontalArrangement = Arrangement.spacedBy(Dimens.itemGap)) {
        Icon(Glyphs.warning, tint = c.ask)
        Column(Modifier.weight(1f)) {
            Text(title, style = ReceptorTheme.type.bodyMedium, color = c.text)
            if (text != null) Text(text, style = ReceptorTheme.type.small, color = c.text)
        }
    }
}

@Composable
fun SheetFields(fields: List<Pair<String, String>>) {
    if (fields.isEmpty()) return
    Gap(Dimens.itemGap)
    FieldList(fields, Modifier.padding(horizontal = Dimens.unit))
}
