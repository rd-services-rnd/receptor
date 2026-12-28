package app.receptor.uikit.page

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.SegmentedListItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import app.receptor.uikit.control.focusRing

@Composable
fun CheckRow(
    title: String,
    isChecked: Boolean,
    onChange: (Boolean) -> Unit,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val look = rememberChoiceRowLook()
    val interaction = remember { MutableInteractionSource() }
    SegmentedListItem(
        checked = isChecked, onCheckedChange = onChange, shapes = look.shapes,
        modifier = Modifier.fillMaxWidth().focusRing(interaction, look.shape).semantics { role = Role.Checkbox }, enabled = enabled,
        colors = look.colors, contentPadding = RowPadding, interactionSource = interaction,
    ) {
        RowContent(
            isUsable = enabled,
            hasMore = subtitle != null,
            leading = leading,
            text = { RowText(title, subtitle, status = null, toChoiceSubtitleColour(isChecked), isSubtitleOneLine = false) },
            end = {
                Checkbox(isChecked, onCheckedChange = null)
            },
        )
    }
}
