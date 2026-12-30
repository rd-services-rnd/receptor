package app.receptor.uikit.page

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.fadeMotion
import app.receptor.uikit.theme.moveMotion

@Composable
fun PageMarks(current: Int, count: Int, previousLabel: String, nextLabel: String, onMove: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        MoveButton(Glyphs.previous, previousLabel, current - 1, isShown = current > 0, onMove)
        repeat(count) { PageMark(isCurrent = it == current) }
        MoveButton(Glyphs.next, nextLabel, current + 1, isShown = current < count - 1, onMove)
    }
}

@Composable
private fun MoveButton(icon: Int, label: String, target: Int, isShown: Boolean, onMove: (Int) -> Unit) {
    if (isShown) IconButton(icon, label) { onMove(target) } else Spacer(Modifier.size(Dimens.touch))
}

@Composable
private fun PageMark(isCurrent: Boolean) {
    val colour by animateColorAsState(if (isCurrent) ReceptorTheme.colors.accent else ReceptorTheme.colors.edge, fadeMotion(), label = "mark")
    val width by animateDpAsState(if (isCurrent) Dimens.pageMarkCurrent else Dimens.pageMark, moveMotion(), label = "mark width")
    Box(Modifier.padding(horizontal = Dimens.unit).width(width).height(Dimens.pageMark).clip(ReceptorShapes.full).background(colour))
}
