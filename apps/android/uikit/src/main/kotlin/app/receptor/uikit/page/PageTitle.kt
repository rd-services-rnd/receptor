package app.receptor.uikit.page

import app.receptor.uikit.R
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow

class TitleCollapse internal constructor(internal val behaviour: TopAppBarScrollBehavior, private val hasTitleToCollapse: MutableState<Boolean>) {
    @Composable
    internal fun CollapseWhileShown() = DisposableEffect(hasTitleToCollapse) {
        hasTitleToCollapse.value = true
        onDispose { hasTitleToCollapse.value = false }
    }
}

@Composable
fun rememberTitleCollapse(): TitleCollapse {
    val hasTitleToCollapse = remember { mutableStateOf(false) }
    return TitleCollapse(TopAppBarDefaults.exitUntilCollapsedScrollBehavior(canScroll = { hasTitleToCollapse.value }), hasTitleToCollapse)
}

fun Modifier.collapsesTitle(collapse: TitleCollapse): Modifier = nestedScroll(collapse.behaviour.nestedScrollConnection)

@Composable
fun PageTitle(
    title: String,
    onUp: (() -> Unit)?,
    collapse: TitleCollapse,
    scrolled: Boolean,
    action: BarAction? = null,
) {
    when {
        !hasRoomForPinnedButtons() -> TopBar(title, onUp, action = action, scrolled = scrolled)
        onUp == null -> TitleWithoutUp(title, scrolled, action)
        else -> CollapsingTitle(title, onUp, collapse, scrolled, action)
    }
}

@Composable
private fun TitleWithoutUp(title: String, scrolled: Boolean, action: BarAction?) =
    BarFrame(scrolled, Modifier, start = Dimens.margin) {
        Text(
            title,
            style = ReceptorTheme.type.pageTitle,
            color = ReceptorTheme.colors.text,
            modifier = Modifier.weight(1f).padding(vertical = Dimens.inset).semantics { heading() },
        )
        action?.let { TitleAction(it) }
    }

@Composable
private fun CollapsingTitle(title: String, onUp: () -> Unit, collapse: TitleCollapse, scrolled: Boolean, action: BarAction?) {
    collapse.CollapseWhileShown()
    BarSurface(scrolled, Modifier) {
        MediumFlexibleTopAppBar(
            title = {
                Text(title, maxLines = TITLE_LINES, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
            },
            modifier = Modifier.pageColumn(),
            navigationIcon = { IconButton(Glyphs.back, stringResource(R.string.common_back), onUp) },
            actions = { action?.let { TitleAction(it) } },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                scrolledContainerColor = Color.Transparent,
                titleContentColor = ReceptorTheme.colors.text,
            ),
            scrollBehavior = collapse.behaviour,
        )
    }
}

@Composable
private fun TitleAction(action: BarAction) {
    if (action.icon == null) QuietButton(action.label, action.onClick) else IconButton(action.icon, action.label, action.onClick)
}
