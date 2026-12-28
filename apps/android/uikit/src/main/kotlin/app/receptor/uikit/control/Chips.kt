package app.receptor.uikit.control

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.Icon

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { ChipText(text) },
        modifier = modifier.focusRing(interaction, FilterChipDefaults.shape),
        border = toChipBorder(selected),
        leadingIcon = if (selected) { { ChipIcon(Glyphs.tick) } } else null,
        interactionSource = interaction,
    )
}

@Composable
fun MenuChip(text: String, hasChoice: Boolean, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    FilterChip(
        selected = hasChoice,
        onClick = onOpen,
        label = { ChipText(text) },
        modifier = modifier.semantics { role = Role.DropdownList }.focusRing(interaction, FilterChipDefaults.shape),
        border = toChipBorder(hasChoice),
        trailingIcon = { ChipIcon(Glyphs.dropDown) },
        interactionSource = interaction,
    )
}

@Composable
private fun toChipBorder(isSelected: Boolean) =
    FilterChipDefaults.filterChipBorder(enabled = true, selected = isSelected, borderColor = ReceptorTheme.colors.edge)

@Composable
private fun ChipIcon(icon: Int) = Icon(icon, tint = LocalContentColor.current, size = FilterChipDefaults.IconSize)

@Composable
private fun ChipText(text: String) = Text(text, modifier = Modifier.padding(vertical = Dimens.unit))
