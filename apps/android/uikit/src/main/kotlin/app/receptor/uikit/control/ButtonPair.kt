package app.receptor.uikit.control

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import app.receptor.uikit.theme.Dimens

internal fun isButtonPairStacked(oneLineWidths: List<Int>, width: Int, gap: Int): Boolean = oneLineWidths.any { it > (width - gap) / 2 }

@Composable
fun ButtonPair(modifier: Modifier = Modifier, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    Layout(listOf(first, second), modifier.fillMaxWidth()) { slots, constraints ->
        val buttons = slots.map { it.single() }
        val gap = Dimens.stackGap.roundToPx()
        val width = constraints.maxWidth
        val isStacked = isButtonPairStacked(buttons.map { it.maxIntrinsicWidth(Constraints.Infinity) }, width, gap)
        val placed = buttons.map { it.measure(Constraints.fixedWidth(if (isStacked) width else (width - gap) / 2)) }
        val height = if (isStacked) placed.sumOf { it.height } + gap else placed.maxOf { it.height }
        layout(width, height) {
            placed[0].placeRelative(0, 0)
            if (isStacked) placed[1].placeRelative(0, placed[0].height + gap) else placed[1].placeRelative(width - placed[1].width, 0)
        }
    }
}
