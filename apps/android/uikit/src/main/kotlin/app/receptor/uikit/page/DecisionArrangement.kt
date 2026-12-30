package app.receptor.uikit.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.Density
import kotlin.math.roundToInt

private const val MOST_ABOVE = 0.18f
private const val SHORT_RESULT = 1f / 3

object DecisionArrangement : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        var top = toSpaceAbove(totalSize, sizes.sum())
        sizes.forEachIndexed { index, size ->
            outPositions[index] = top
            top += size
        }
    }
}

internal fun toSpaceAbove(room: Int, content: Int): Int {
    val centred = (room - content).coerceAtLeast(0) / 2
    val isShortResult = content < room * SHORT_RESULT
    return if (isShortResult) centred else minOf(centred, (room * MOST_ABOVE).roundToInt())
}
