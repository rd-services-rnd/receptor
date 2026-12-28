package app.receptor.uikit.control

import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction

@Composable
fun TextLine(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    enabled: Boolean = true,
    error: String? = null,
    onDone: (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label, style = ReceptorTheme.type.small) },
        enabled = enabled,
        isError = error != null,
        supportingText = fieldSupport(helper = null, error),
        singleLine = true,
        textStyle = if (mono) ReceptorTheme.type.mono else ReceptorTheme.type.body,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = ImeDone.toKeyboardActions(onDone),
        shape = ReceptorShapes.code,
        modifier = modifier.fillMaxWidth(),
    )
}
