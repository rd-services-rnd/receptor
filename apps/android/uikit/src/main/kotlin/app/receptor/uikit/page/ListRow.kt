package app.receptor.uikit.page

import app.receptor.uikit.R
import app.receptor.uikit.control.Pill
import app.receptor.uikit.control.ReceptorSwitch
import app.receptor.uikit.control.focusRing
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.tabular
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics

sealed interface Trailing {
    data object Copy : Trailing
    data object Share : Trailing
    data object Edit : Trailing
    data object Tick : Trailing
    data object Outside : Trailing
    data class Disclosure(val isExpanded: Boolean) : Trailing
    data class Switch(val checked: Boolean, val enabled: Boolean = true, val onCheckedChange: (Boolean) -> Unit) : Trailing
    data class Pill(val text: String, val isFilled: Boolean = false, val onClick: () -> Unit) : Trailing
}

private const val EXPANDED_DEGREES = 180f

internal data class NestedControlState(val isActive: Boolean, val isDimmed: Boolean)

internal fun toNestedControlState(isRowEnabled: Boolean, isControlEnabled: Boolean) = NestedControlState(
    isActive = isRowEnabled && isControlEnabled,
    isDimmed = isRowEnabled && !isControlEnabled,
)

internal fun isListRowUsable(trailing: Trailing?, enabled: Boolean, hasClick: Boolean): Boolean =
    if (trailing is Trailing.Switch && !hasClick) enabled && trailing.enabled else enabled

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: Int? = null,
    iconTint: Color = ReceptorTheme.colors.text,
    leading: (@Composable () -> Unit)? = icon?.let { { Icon(it, tint = iconTint) } },
    value: String? = null,
    trailing: Trailing? = null,
    enabled: Boolean = true,
    singleLineSubtitle: Boolean = false,
    status: Tone? = null,
    subtitleTint: Color = ReceptorTheme.colors.text2,
    below: (@Composable ColumnScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val look = rememberRowLook()
    val interaction = remember { MutableInteractionSource() }
    val isUsable = isListRowUsable(trailing, enabled, hasClick = onClick != null)
    val isStacked = isRowStacked(LocalDensity.current.fontScale)
    val pill = (trailing as? Trailing.Pill)?.let { pill -> @Composable { modifier: Modifier -> RowPill(pill, enabled, modifier) } }
    val content = @Composable {
        RowContent(
            isUsable = isUsable,
            hasMore = subtitle != null || below != null,
            leading = leading,
            text = {
                RowText(title, subtitle, status, subtitleTint, singleLineSubtitle)
                below?.invoke(this)
                if (isStacked) {
                    value?.let { RowValue(it) }
                    pill?.invoke(StackedPill)
                }
            },
            end = {
                if (!isStacked) {
                    value?.let { RowValue(it) }
                    pill?.invoke(Modifier)
                }
                RowEnd(title, trailing, enabled, hasOwnClick = onClick != null)
            },
        )
    }
    val target = modifier.fillMaxWidth().focusRing(interaction, look.shape)
    when {
        trailing is Trailing.Switch && onClick == null -> SegmentedListItem(
            checked = trailing.checked, onCheckedChange = trailing.onCheckedChange, shapes = look.shapes,
            modifier = target.semantics { role = Role.Switch }, enabled = isUsable,
            colors = look.colors, contentPadding = RowPadding, interactionSource = interaction, content = content,
        )
        onClick != null -> SegmentedListItem(
            onClick = onClick, shapes = look.shapes, modifier = target.semantics { role = Role.Button }, enabled = enabled,
            colors = look.colors, contentPadding = RowPadding, interactionSource = interaction, content = content,
        )
        else -> SegmentedListItem(
            shapes = look.shapes, modifier = modifier.fillMaxWidth(), enabled = isUsable,
            colors = look.colors, contentPadding = RowPadding, content = content,
        )
    }
}

@Composable
private fun RowValue(text: String) =
    Text(text, style = ReceptorTheme.type.small.tabular(), color = ReceptorTheme.colors.text2)

@Composable
private fun RowPill(pill: Trailing.Pill, isRowEnabled: Boolean, modifier: Modifier) {
    val control = toNestedControlState(isRowEnabled, isControlEnabled = true)
    Pill(pill.text, pill.onClick, modifier, isFilled = pill.isFilled, enabled = control.isActive, isDimmed = control.isDimmed)
}

@Composable
private fun RowEnd(title: String, trailing: Trailing?, isRowEnabled: Boolean, hasOwnClick: Boolean) {
    val c = ReceptorTheme.colors
    when (trailing) {
        null, is Trailing.Pill -> Unit
        Trailing.Copy -> Icon(Glyphs.copy, tint = c.text2)
        Trailing.Share -> Icon(Glyphs.share, tint = c.text2)
        Trailing.Edit -> Icon(Glyphs.edit, tint = c.text2)
        Trailing.Tick -> Icon(Glyphs.tick, tint = c.ok, contentDescription = stringResource(R.string.common_done))
        Trailing.Outside -> Icon(Glyphs.upRight, tint = c.text2)
        is Trailing.Disclosure -> Icon(Glyphs.dropDown, tint = c.text2, modifier = Modifier.rotate(if (trailing.isExpanded) EXPANDED_DEGREES else 0f))
        is Trailing.Switch -> {
            val control = toNestedControlState(isRowEnabled, trailing.enabled)
            if (hasOwnClick) VerticalDivider(Modifier.height(Dimens.switchDivider), color = c.edge)
            ReceptorSwitch(
                trailing.checked,
                onCheckedChange = trailing.onCheckedChange.takeIf { hasOwnClick },
                modifier = if (hasOwnClick) Modifier.semantics { contentDescription = title } else Modifier,
                enabled = if (hasOwnClick) control.isActive else true,
                isDimmed = hasOwnClick && control.isDimmed,
            )
        }
    }
}
