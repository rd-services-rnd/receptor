package app.receptor.uikit.control

import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme

private const val SOME_TEXT = "•"

@Composable
fun FieldFrame(
    label: String,
    isEmpty: Boolean,
    interaction: InteractionSource,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    helper: String? = null,
    error: String? = null,
    field: @Composable () -> Unit,
) {
    val halfLabelHeight = with(LocalDensity.current) { ReceptorTheme.type.small.lineHeight.toDp() / 2 }
    Box(
        modifier.fillMaxWidth().padding(top = halfLabelHeight).defaultMinSize(minHeight = OutlinedTextFieldDefaults.MinHeight),
        propagateMinConstraints = true,
    ) {
        OutlinedTextFieldDefaults.DecorationBox(
            value = if (isEmpty) "" else SOME_TEXT,
            innerTextField = field,
            enabled = enabled,
            singleLine = true,
            visualTransformation = VisualTransformation.None,
            interactionSource = interaction,
            isError = error != null,
            label = { Text(label, style = ReceptorTheme.type.small) },
            supportingText = fieldSupport(helper, error),
            container = {
                OutlinedTextFieldDefaults.Container(enabled, isError = error != null, interactionSource = interaction, shape = ReceptorShapes.code)
            },
        )
    }
}

internal fun fieldSupport(helper: String?, error: String?): (@Composable () -> Unit)? {
    val text = error ?: helper ?: return null
    val announced = if (error != null) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier
    return { Text(text, style = ReceptorTheme.type.small, modifier = announced) }
}
