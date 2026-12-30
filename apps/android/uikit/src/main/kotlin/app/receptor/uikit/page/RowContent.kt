package app.receptor.uikit.page

import app.receptor.uikit.control.toEnabledAlpha
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.ListItemColors
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow

val LocalRowsKeepTheirShape = staticCompositionLocalOf { false }

private const val STACKED_FONT_SCALE = 1.5f

fun isRowStacked(fontScale: Float): Boolean = fontScale >= STACKED_FONT_SCALE

internal val RowPadding = PaddingValues(horizontal = Dimens.inset, vertical = Dimens.rowInset)

internal val StackedPill = Modifier.padding(top = Dimens.unit)

internal class RowLook(val shape: CornerBasedShape, val shapes: ListItemShapes, val colors: ListItemColors)

@Composable
internal fun rememberRowLook(): RowLook =
    buildRowLook(chosenContainer = toRowContainer(LocalRowPlace.current), chosenContent = ReceptorTheme.colors.text)

@Composable
internal fun rememberChoiceRowLook(): RowLook =
    buildRowLook(chosenContainer = ReceptorTheme.colors.chosen, chosenContent = ReceptorTheme.colors.onChosen)

@Composable
private fun buildRowLook(chosenContainer: Color, chosenContent: Color): RowLook {
    val place = LocalRowPlace.current
    val shape = toRowShape(place)
    val text = ReceptorTheme.colors.text
    val container = toRowContainer(place)
    val pressed = if (LocalRowsKeepTheirShape.current) shape else ReceptorShapes.group
    return RowLook(
        shape,
        ListItemDefaults.shapes(shape, selectedShape = shape, pressedShape = pressed, focusedShape = shape, hoveredShape = shape, draggedShape = shape),
        ListItemDefaults.segmentedColors(
            containerColor = container, disabledContainerColor = container, selectedContainerColor = chosenContainer,
            contentColor = text, disabledContentColor = text, selectedContentColor = chosenContent,
        ),
    )
}

@Composable
private fun toRowContainer(place: RowPlace): Color = if (place is RowPlace.InGroup) ReceptorTheme.colors.surface else Color.Transparent

@Composable
internal fun RowContent(
    isUsable: Boolean,
    hasMore: Boolean,
    leading: (@Composable () -> Unit)?,
    text: @Composable ColumnScope.() -> Unit,
    end: @Composable RowScope.() -> Unit,
) {
    val minHeight = if (hasMore) Dimens.rowTwoLine else Dimens.row
    Row(
        Modifier.fillMaxWidth().heightIn(min = minHeight - Dimens.rowInset * 2).alpha(toEnabledAlpha(isUsable)),
        horizontalArrangement = Arrangement.spacedBy(Dimens.inset),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Dimens.inset)) {
            leading?.let { BesideFirstLine(it) }
            Column(Modifier.weight(1f).align(if (hasMore) Alignment.Top else Alignment.CenterVertically), content = text)
        }
        end()
    }
}

@Composable
private fun BesideFirstLine(content: @Composable () -> Unit) {
    val lineHeight = with(LocalDensity.current) { ReceptorTheme.type.bodyMedium.lineHeight.toDp() }
    Box(Modifier.heightIn(min = lineHeight), contentAlignment = Alignment.Center) { content() }
}

@Composable
internal fun RowText(title: String, subtitle: String?, status: Tone?, subtitleTint: Color, isSubtitleOneLine: Boolean) {
    if (status == null) Text(title, style = ReceptorTheme.type.bodyMedium.copy(lineBreak = LineBreak.Heading))
    else StatusLine(title, status, inRow = true)
    if (subtitle != null) Text(
        subtitle, style = ReceptorTheme.type.small, color = subtitleTint,
        maxLines = if (isSubtitleOneLine) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
    )
}
