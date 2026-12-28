package app.receptor.module.pin

import android.content.Context
import android.graphics.Rect
import android.text.InputType
import android.text.method.TransformationMethod
import android.view.View
import android.view.WindowInsets
import android.widget.EditText

internal class PinBox(context: Context) : TypedDigits {
    val view = EditText(context).apply {
        setSingleLine(true)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        transformationMethod = HiddenDigits
        setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        isLongClickable = false
        isSaveEnabled = false
        background = null
        setPadding(0, 0, 0, 0)
    }

    override val text: CharSequence get() = view.text

    override fun clear() = view.text.clear()

    fun showKeyboard() {
        view.post {
            view.requestFocus()
            view.windowInsetsController?.show(WindowInsets.Type.ime())
        }
    }

    private object HiddenDigits : TransformationMethod {
        override fun getTransformation(source: CharSequence, view: View): CharSequence = object : CharSequence {
            override val length get() = source.length
            override fun get(index: Int) = '•'
            override fun subSequence(startIndex: Int, endIndex: Int) = "•".repeat(endIndex - startIndex)
            override fun toString() = subSequence(0, length)
        }

        override fun onFocusChanged(view: View, sourceText: CharSequence, focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) = Unit
    }
}
