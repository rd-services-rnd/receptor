package app.receptor.uikit.page

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.Density

object SpreadPageArrangement : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) =
        toPositionsWithLastAtBottom(totalSize, sizes).copyInto(outPositions).let { }
}

internal fun toPositionsWithLastAtBottom(room: Int, sizes: IntArray): IntArray {
    val spare = (room - sizes.sum()).coerceAtLeast(0)
    var top = 0
    return IntArray(sizes.size) { index ->
        val space = if (index == sizes.lastIndex) spare else 0
        (top + space).also { top += sizes[index] }
    }
}
