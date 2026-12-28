package app.receptor.module.screen

import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenRequest

internal object ScreenTyping {
    fun type(
        args: ScreenRequest.Type,
        readText: () -> CharSequence?,
        writeText: (String) -> Boolean,
        forgetCachedNodes: () -> Unit,
    ) {
        try {
            val text = if (args.append) readText()?.toString().orEmpty() + args.text else args.text
            if (!writeText(text)) throw ModuleCallFailure(ScreenRefusal.FAILED)
        } finally {
            if (args.secret) forgetCachedNodes()
        }
    }
}
