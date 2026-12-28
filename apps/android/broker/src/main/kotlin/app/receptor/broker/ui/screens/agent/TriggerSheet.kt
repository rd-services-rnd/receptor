package app.receptor.broker.ui.screens.agent

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.events.Triggers
import app.receptor.broker.ui.*
import app.receptor.uikit.control.DestructiveButton
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import receptor.core.audit.AuditAction

@Composable
internal fun TriggerSheet(app: BrokerApp, trigger: Triggers.Trigger, onDismiss: () -> Unit) {
    var isDeleting by rememberSaveable(trigger.id) { mutableStateOf(false) }
    if (isDeleting) DeleteTriggerDialog(app, trigger, onDismiss) else TriggerDetails(trigger, onDismiss) { isDeleting = true }
}

@Composable
private fun TriggerDetails(trigger: Triggers.Trigger, onDismiss: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val res = context.resources
    val whenText = triggerWhen(trigger, res::getStringWithArgs) { clockAt(context, it) }
    val runs = triggerRuns(trigger, res::getStringWithArgs)
    Sheet(onDismiss) {
        Column(Modifier.padding(horizontal = Dimens.unit)) {
            SheetTitle(trigger.name)
            Text(stringResource(R.string.connections_trigger_sentence, whenText, triggerDoes(res, trigger)),
                style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text, modifier = Modifier.padding(top = Dimens.unit))
            Text(
                trigger.lastRun?.let { stringResource(R.string.connections_trigger_ran, date(trigger.created), ago(it, LocalContext.current::getStringWithArgs), runs) }
                    ?: stringResource(R.string.connections_trigger_made, date(trigger.created), runs),
                style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2, modifier = Modifier.padding(top = Dimens.unit),
            )
        }
        listTriggerRules(trigger, res::getStringWithArgs).forEach { rule ->
            SectionLabel(stringResource(rule.label), top = Dimens.inset)
            CodeBlock(rule.rule)
        }
        Gap(Dimens.inset)
        CodeBlock(trigger.target)
        Gap(Dimens.inset)
        DestructiveButton(stringResource(R.string.connections_delete_trigger), onDelete, Modifier.fillMaxWidth())
    }
}

@Composable
private fun DeleteTriggerDialog(app: BrokerApp, trigger: Triggers.Trigger, onDismiss: () -> Unit) {
    val delete = SheetAction(stringResource(R.string.connections_delete_trigger), SheetAction.Kind.DESTRUCTIVE) {
        app.triggers.removeById(trigger.id)
        app.ownerDid(AuditAction.TRIGGER_REMOVE, trigger.name)
    }
    ConfirmDialog(
        stringResource(R.string.connections_delete_trigger_ask, trigger.name),
        stringResource(R.string.connections_delete_trigger_line),
        delete,
        onDismiss,
    )
}
