package app.receptor.uikit.control

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.ui.text.input.ImeAction

internal object ImeDone {
    fun toKeyboardActions(onDone: (() -> Unit)?): KeyboardActions =
        if (onDone == null) KeyboardActions.Default
        else KeyboardActions(onDone = {
            defaultKeyboardAction(ImeAction.Done)
            onDone()
        })

    fun toKeyboardActionHandler(onDone: (() -> Unit)?): KeyboardActionHandler? =
        onDone?.let { submit -> KeyboardActionHandler { performDefaultAction -> performDefaultAction(); submit() } }
}
