package app.receptor.uikit.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.Density
import kotlin.math.roundToInt

private const val SPARE_SHARE_ABOVE = 0.45f

object ShortPageArrangement : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        var top = toSpaceAbove(totalSize, sizes.sum())
        sizes.forEachIndexed { index, size ->
            outPositions[index] = top
            top += size
        }
    }
}

internal fun toSpaceAbove(room: Int, content: Int): Int =
    ((room - content).coerceAtLeast(0) * SPARE_SHARE_ABOVE).roundToInt()
