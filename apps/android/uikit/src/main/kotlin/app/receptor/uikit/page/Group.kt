package app.receptor.uikit.page

import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

internal sealed interface RowPlace {
    data object OnItsOwn : RowPlace
    data class InGroup(val index: Int, val count: Int) : RowPlace
}

internal val LocalRowPlace = compositionLocalOf<RowPlace> { RowPlace.OnItsOwn }

internal fun toRowShape(place: RowPlace): CornerBasedShape {
    val outer = ReceptorShapes.group
    if (place !is RowPlace.InGroup) return outer
    val inner = ReceptorShapes.groupInner
    val top = if (place.index == 0) outer else inner
    val bottom = if (place.index == place.count - 1) outer else inner
    return outer.copy(topStart = top.topStart, topEnd = top.topEnd, bottomStart = bottom.bottomStart, bottomEnd = bottom.bottomEnd)
}

class GroupScope internal constructor() {
    internal val items = mutableListOf<@Composable () -> Unit>()
    fun item(content: @Composable () -> Unit) { items += content }
}

@Composable
fun Group(modifier: Modifier = Modifier, content: GroupScope.() -> Unit) {
    val rows = GroupScope().apply(content).items
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.rowGap)) {
        rows.forEachIndexed { index, row -> PlacedRow(index, rows.size, row) }
    }
}

@Composable
fun GroupItem(index: Int, count: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth().padding(top = if (index == 0) 0.dp else Dimens.rowGap)) { PlacedRow(index, count, content) }
}

@Composable
private fun PlacedRow(index: Int, count: Int, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalRowPlace provides RowPlace.InGroup(index, count), content = content)
}

@Composable
fun Card(modifier: Modifier = Modifier, picture: (@Composable () -> Unit)? = null, content: (@Composable ColumnScope.() -> Unit)?) {
    Column(modifier.fillMaxWidth().clip(ReceptorShapes.group).background(ReceptorTheme.colors.surface)) {
        picture?.invoke()
        content?.let { Column(Modifier.fillMaxWidth().padding(Dimens.inset), content = it) }
    }
}
