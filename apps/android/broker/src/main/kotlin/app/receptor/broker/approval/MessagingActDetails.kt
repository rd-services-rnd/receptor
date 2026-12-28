package app.receptor.broker.approval

import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.screen.ScreenFrame
import app.receptor.broker.screen.ScreenText
import app.receptor.broker.screen.ScreenSwipe
import app.receptor.broker.screen.ScreenTap
import app.receptor.broker.screen.ScreenType
import receptor.core.apps.AppLabels.Fallback
import receptor.core.cli.Call
import receptor.core.cli.screen.ScreenDescriptionInput
import receptor.core.policy.MessagingAct
import receptor.core.policy.Redact
import receptor.core.modules.screen.Node
import receptor.core.modules.screen.NodeFlag

internal fun readMessagingAct(app: BrokerApp, call: Call, pkg: String, target: Node?, frame: ScreenFrame?): MessagingAct? {
    val label = app.labels.readOrUsePackageName(pkg, Fallback.HEALTH_CONNECT)
    val screen = BrokerLog.catchAndRecordFailure("Messaging request screen details unavailable") {
        readScreenDetails(app, pkg, target, frame)
    }.getOrNull()
    return when (val command = call.command) {
        is ScreenTap, is ScreenSwipe -> MessagingAct.Tap(label, null, screen?.draft, screen?.element)
        is ScreenType -> MessagingAct.Type(label, null, call.arguments(command.arguments).text.getOrNull())
        else -> null
    }
}

private class ScreenDetails(val draft: String?, val element: String?)

private fun readScreenDetails(app: BrokerApp, pkg: String, target: Node?, frame: ScreenFrame?): ScreenDetails {
    val visible = frame?.takeIf { it.packageName == pkg }?.nodes.orEmpty().filter {
        NodeFlag.VISIBLE in it.flags && !app.typedPinMask.isMasked(pkg, it.toField())
    }
    val element = target?.takeUnless {
        NodeFlag.PASSWORD in it.flags || NodeFlag.EDITABLE in it.flags || app.typedPinMask.isMasked(pkg, it.toField())
    }?.let { node -> MessagingActDetails.findElement(ScreenText.redact(app, node.text), ScreenText.redact(app, node.desc)) }
    val draft = visible.singleOrNull {
        NodeFlag.FOCUSED in it.flags && NodeFlag.EDITABLE in it.flags && NodeFlag.PASSWORD !in it.flags && it.text != it.hint
    }?.text
    return ScreenDetails(ScreenText.redact(app, draft).toNonBlank(), element)
}

internal object MessagingActDetails {
    fun findElement(text: CharSequence?, contentDescription: CharSequence?): String? =
        (text.toNonBlank() ?: contentDescription.toNonBlank())?.let(Redact::hideCodes)?.take(ScreenDescriptionInput.MAX_TARGET_TEXT)
}

private fun CharSequence?.toNonBlank(): String? = this?.toString()?.takeIf { it.isNotBlank() }
