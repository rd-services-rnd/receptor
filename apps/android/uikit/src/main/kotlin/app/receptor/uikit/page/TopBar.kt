package app.receptor.uikit.page

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.focusRing
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.fadeMotion
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.R

val ScrollState.scrolled: Boolean get() = value > 0
val LazyListState.scrolled: Boolean get() = firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > 0

internal const val TITLE_LINES = 2

data class BarAction(val icon: Int? = null, val label: String, val onClick: () -> Unit)

@Composable
fun BarFrame(
    scrolled: Boolean,
    modifier: Modifier,
    start: androidx.compose.ui.unit.Dp,
    column: Modifier = Modifier.pageColumn(),
    minHeight: androidx.compose.ui.unit.Dp = Dimens.topBar,
    content: @Composable RowScope.() -> Unit,
) {
    BarSurface(scrolled, modifier) {
        Row(
            column.fillMaxWidth().heightIn(min = minHeight).padding(start = start, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { content() }
    }
}

@Composable
internal fun BarSurface(scrolled: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val c = ReceptorTheme.colors
    val fill by animateColorAsState(if (scrolled) c.bar else c.bg, fadeMotion(), label = "bar")
    Box(modifier.fillMaxWidth().background(fill).statusBarsPadding()) { content() }
}

@Composable
fun IconButton(icon: Int, label: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        shapes = IconButtonDefaults.shapes(),
        modifier = Modifier.focusRing(interaction, ReceptorShapes.full),
        interactionSource = interaction,
    ) { Icon(icon, contentDescription = label) }
}

@Composable
fun TopBar(
    title: String,
    onUp: (() -> Unit)?,
    modifier: Modifier = Modifier,
    action: BarAction? = null,
    scrolled: Boolean = false,
) {
    val textAction = action?.takeIf { it.icon == null }
    BarFrame(scrolled, modifier, start = if (onUp != null) 4.dp else Dimens.margin) {
        if (onUp != null) {
            val besideTitle = if (textAction != null) Modifier.align(Alignment.Top).height(Dimens.topBar) else Modifier
            Box(besideTitle, contentAlignment = Alignment.Center) {
                IconButton(Glyphs.back, stringResource(R.string.common_back), onUp)
            }
            Spacer(Modifier.width(4.dp))
        }
        val headingModifier = Modifier.semantics { heading() }
        val type = ReceptorTheme.type.title
        val color = ReceptorTheme.colors.text
        if (textAction != null) {
            FlowRow(Modifier.weight(1f), itemVerticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.heightIn(min = Dimens.topBar), contentAlignment = Alignment.CenterStart) {
                    Text(title, style = type, color = color, modifier = headingModifier)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    QuietButton(textAction.label, textAction.onClick)
                }
            }
        } else {
            Text(
                title, style = type, color = color,
                maxLines = TITLE_LINES,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).then(headingModifier),
            )
            action?.icon?.let { IconButton(it, action.label, action.onClick) }
        }
    }
}
