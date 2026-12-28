package app.receptor.uikit.control

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.switchTick

@Composable
fun ReceptorSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isDimmed: Boolean = !enabled,
) {
    val interaction = remember { MutableInteractionSource() }
    val isControl = onCheckedChange != null
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = if (isControl) modifier.focusRing(interaction, ReceptorShapes.full).swallowTapsUnless(enabled) else modifier,
        thumbContent = if (checked) { { Icon(Glyphs.tick, tint = LocalContentColor.current, size = SwitchDefaults.IconSize) } } else null,
        enabled = enabled,
        colors = SwitchDefaults.colors(checkedIconColor = MaterialTheme.colorScheme.switchTick).withFullColourWhileDisabledIf(!isDimmed),
        interactionSource = interaction,
    )
}

private fun SwitchColors.withFullColourWhileDisabledIf(isFullColour: Boolean): SwitchColors =
    if (!isFullColour) this else copy(
        disabledCheckedThumbColor = checkedThumbColor,
        disabledCheckedTrackColor = checkedTrackColor,
        disabledCheckedBorderColor = checkedBorderColor,
        disabledCheckedIconColor = checkedIconColor,
        disabledUncheckedThumbColor = uncheckedThumbColor,
        disabledUncheckedTrackColor = uncheckedTrackColor,
        disabledUncheckedBorderColor = uncheckedBorderColor,
        disabledUncheckedIconColor = uncheckedIconColor,
    )
