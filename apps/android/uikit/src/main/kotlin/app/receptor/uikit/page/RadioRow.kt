package app.receptor.uikit.page

import app.receptor.uikit.control.focusRing
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics

@Composable
fun RadioGroup(modifier: Modifier = Modifier, content: GroupScope.() -> Unit) =
    Group(modifier.selectableGroup(), content)

@Composable
fun RadioRow(
    title: String,
    isSelected: Boolean,
    onSelect: (() -> Unit)?,
    subtitle: String? = null,
    singleLineSubtitle: Boolean = false,
) {
    val look = rememberChoiceRowLook()
    val interaction = remember { MutableInteractionSource() }
    SegmentedListItem(
        selected = isSelected, onClick = { onSelect?.invoke() }, shapes = look.shapes,
        modifier = Modifier.fillMaxWidth().focusRing(interaction, look.shape), enabled = onSelect != null,
        colors = look.colors, contentPadding = RowPadding, interactionSource = interaction,
    ) {
        RowContent(
            isUsable = onSelect != null,
            hasMore = subtitle != null,
            leading = { RadioButton(isSelected, onClick = null, modifier = Modifier.clearAndSetSemantics {}) },
            text = { RowText(title, subtitle, status = null, toChoiceSubtitleColour(isSelected), singleLineSubtitle) },
            end = {},
        )
    }
}

@Composable
internal fun toChoiceSubtitleColour(isChosen: Boolean): Color =
    if (isChosen) ReceptorTheme.colors.onChosen else ReceptorTheme.colors.text2
