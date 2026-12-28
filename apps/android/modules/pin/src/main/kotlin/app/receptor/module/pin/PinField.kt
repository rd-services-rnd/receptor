package app.receptor.module.pin

import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import app.receptor.uikit.control.FieldFrame
import app.receptor.uikit.theme.ReceptorTheme

internal class PinFieldEvents(val onEdited: () -> Unit, val onLeft: () -> Unit, val onKeyboardAction: () -> Unit)

@Composable
internal fun PinField(
    box: PinBox,
    label: String,
    keyboardAction: Int,
    events: PinFieldEvents,
    enabled: Boolean,
    helper: String? = null,
    error: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val latest by rememberUpdatedState(events)
    var isEmpty by remember(box) { mutableStateOf(box.text.isEmpty()) }
    DisposableEffect(box) {
        val watcher = AfterEdit {
            isEmpty = box.text.isEmpty()
            latest.onEdited()
        }
        box.view.addTextChangedListener(watcher)
        box.view.onFocusChangeListener = FocusReporter(interaction) { latest.onLeft() }
        box.view.setOnEditorActionListener { _, action, _ ->
            val isOwnAction = action == keyboardAction
            if (isOwnAction) latest.onKeyboardAction()
            isOwnAction
        }
        onDispose {
            box.view.removeTextChangedListener(watcher)
            box.view.onFocusChangeListener = null
            box.view.setOnEditorActionListener(null)
        }
    }
    val textColour = ReceptorTheme.colors.text.toArgb()
    val textSizeSp = ReceptorTheme.type.body.fontSize.value
    FieldFrame(label, isEmpty, interaction, enabled = enabled, helper = helper, error = error) {
        AndroidView(
            factory = { box.view.apply { imeOptions = keyboardAction } },
            modifier = Modifier.fillMaxWidth(),
            update = { view ->
                view.isEnabled = enabled
                view.setTextColor(textColour)
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
                view.textCursorDrawable?.mutate()?.setTint(textColour)
                view.accessibilityDelegate = SpokenField(label, error)
            },
        )
    }
}

private class AfterEdit(private val onEdited: () -> Unit) : TextWatcher {
    override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
    override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
    override fun afterTextChanged(text: Editable) = onEdited()
}

private class FocusReporter(private val interaction: MutableInteractionSource, private val onLeft: () -> Unit) : View.OnFocusChangeListener {
    private var focus: FocusInteraction.Focus? = null

    override fun onFocusChange(view: View, hasFocus: Boolean) {
        if (hasFocus) {
            focus = FocusInteraction.Focus().also(interaction::tryEmit)
            return
        }
        focus?.let { interaction.tryEmit(FocusInteraction.Unfocus(it)) }
        focus = null
        onLeft()
    }
}

private class SpokenField(private val label: String, private val error: String?) : View.AccessibilityDelegate() {
    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(host, info)
        info.hintText = label
        info.isShowingHintText = (host as EditText).text.isEmpty()
        info.isContentInvalid = error != null
        info.error = error
    }
}
