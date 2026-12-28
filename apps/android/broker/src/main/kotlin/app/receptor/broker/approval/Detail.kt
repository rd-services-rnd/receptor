package app.receptor.broker.approval

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.page.Banner
import app.receptor.uikit.page.CodeBlock
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.page.Field
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.page.QuoteBlock
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.apps.AppAccess
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.approval.Approvals
import app.receptor.broker.R
import app.receptor.broker.risk.Risks

private val TextInset = Modifier.padding(horizontal = Dimens.unit)

@Composable
internal fun ApprovalActivity.Detail(r: Approvals.Request, modeTitle: String?) {
    if (r.kind == Approvals.Kind.SIGN_IN) {
        SignInDetail(r)
        return
    }
    RequesterField(r, modeTitle)
    when {
        r.kind == Approvals.Kind.WORK_IN_APP -> {
            r.description?.title?.let { Field(stringResource(R.string.approval_to), it, TextInset) }
        }
        r.kind == Approvals.Kind.MESSAGING_ACT -> MessagingFields(r)
        r.steps.isNotEmpty() -> StepDetails(r)
        else -> ActionFields(r)
    }
    if (r.steps.isEmpty() && r.action.isNotBlank()) {
        Spacer(Modifier.height(Dimens.stackGap))
        CodeBlock(r.action)
    }
    if (r.kind == Approvals.Kind.ALLOW_SITE) {
        Spacer(Modifier.height(Dimens.inset))
        Banner(title = stringResource(R.string.sites_send_warning), icon = Glyphs.warning)
    }
    val provenance = r.provenance
    if (provenance != null) {
        Spacer(Modifier.height(Dimens.inset))
        Banner(title = provenance, text = stringResource(R.string.approval_warning_check), icon = Glyphs.warning)
    }
    if (r.kind != Approvals.Kind.WORK_IN_APP && provenance == null) {
        r.why?.let {
            Spacer(Modifier.height(Dimens.inset))
            Text(stringResource(R.string.approval_says, r.who, it), style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2, modifier = TextInset)
        }
    }
}

@Composable
private fun RequesterField(r: Approvals.Request, modeTitle: String?) {
    if (r.kind.hasAgentInTitle) {
        modeTitle?.let { Field(stringResource(R.string.connections_mode), it, TextInset) }
    } else {
        Field(stringResource(R.string.approval_asked_by), r.who, TextInset, supportingText = modeTitle)
    }
}

@Composable
private fun ApprovalActivity.SignInDetail(r: Approvals.Request) {
    val c = ReceptorTheme.colors
    val t = ReceptorTheme.type
    if (r.who != r.clientName) Field(stringResource(R.string.connections_name), r.who, TextInset)
    if (r.returnsTo.isNotEmpty()) Field(stringResource(R.string.approval_returns_to), r.returnsTo, TextInset)
    ApprovalFlows.findRouteText(r.via, this::getStringWithArgs)?.let { route ->
        Text(route, style = t.small, color = c.text2, modifier = TextInset.padding(top = Dimens.unit))
    }
    Spacer(Modifier.height(Dimens.inset))
    Text(stringResource(R.string.approval_sign_in_unexpected), style = t.body, color = c.text2, modifier = TextInset)
}

@Composable
internal fun WorkInAppNote(r: Approvals.Request, excluded: Set<AppAccess>) {
    val label = r.appLabel ?: stringResource(R.string.approval_this_app)
    val isHealthConnect = r.appPackage in receptor.core.apps.SystemPackages.HEALTH_CONNECT
    if (isHealthConnect || AppAccess.ACT !in excluded && AppAccess.UNASKED !in excluded) {
        Text(
            if (isHealthConnect) stringResource(R.string.approval_work_in_app_press_health, label, Risks.Switch.PERMISSIONS.title)
            else stringResource(R.string.approval_work_in_app_press, label),
            style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text, modifier = TextInset,
        )
        Spacer(Modifier.height(Dimens.itemGap))
    }
    Text(stringResource(R.string.approval_work_in_app_after),
        style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2, modifier = TextInset)
}

@Composable
private fun MessagingFields(r: Approvals.Request) {
    val act = r.messagingAct ?: return
    act.chat?.let { Field(stringResource(R.string.approval_chat), it, TextInset) }
    act.typedText?.let {
        Spacer(Modifier.height(Dimens.unit))
        QuoteField(stringResource(R.string.approval_typed), it)
    }
}

@Composable
private fun ActionFields(r: Approvals.Request) {
    r.description?.fields?.forEach { (label, value) ->
        if (label == "Built" && value.endsWith("not merged")) {
            val ask = ReceptorTheme.colors.ask
            Field(label, androidx.compose.ui.text.buildAnnotatedString {
                append(value.removeSuffix("not merged"))
                pushStyle(androidx.compose.ui.text.SpanStyle(color = ask))
                append("not merged")
                pop()
            }, TextInset)
        } else if (label == "Message") {
            QuoteField(label, value)
            Spacer(Modifier.height(Dimens.stackGap))
        } else Field(label, value, TextInset)
    }
}

@Composable
private fun QuoteField(label: String, value: String) {
    Text(label, style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2, modifier = TextInset)
    Spacer(Modifier.height(Dimens.unit))
    QuoteBlock(value)
}

@Composable
private fun StepDetails(r: Approvals.Request) {
    val c = ReceptorTheme.colors
    val t = ReceptorTheme.type
    r.steps.forEach { (number, d, cmd) ->
        Spacer(Modifier.height(Dimens.itemGap))
        Row(TextInset) {
            Text("$number", style = t.smallMedium, color = c.text2, modifier = Modifier.width(Dimens.icon))
            Column(Modifier.weight(1f)) {
                if (d != null) {
                    val to = d.fields.firstOrNull { it.first == "To" }?.second
                    Text(listOfNotNull(d.title, to?.let { stringResource(R.string.approval_step_to, it) }).joinToString(" "), style = t.bodyMedium, color = c.text)
                    d.fields.firstOrNull { it.first == "Message" }?.second?.let {
                        Text(stringResource(R.string.approval_step_message, it), style = t.body, color = c.text)
                    }
                    if (d.change != null) d.fields.forEach { (label, value) ->
                        Text(stringResource(R.string.approval_step_field, label, value), style = t.body, color = c.text)
                    }
                    Spacer(Modifier.height(Dimens.unit))
                }
                CodeBlock(cmd)
            }
        }
    }
}
