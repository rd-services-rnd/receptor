package app.receptor.uikit.page

import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun Page(
    title: String,
    onUp: (() -> Unit)?,
    action: BarAction? = null,
    state: ScrollState = rememberScrollState(),
    buttons: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val collapse = rememberTitleCollapse()
    val pinned = buttons?.takeIf { hasRoomForPinnedButtons() }
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg).imePadding().collapsesTitle(collapse)) {
        PageTitle(title, onUp, collapse, scrolled = state.scrolled, action = action)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(state)
                .then(if (pinned == null) Modifier.navigationBarsPadding() else Modifier)
                .pageColumn()
                .padding(start = Dimens.margin, end = Dimens.margin, bottom = Dimens.section),
        ) {
            PageNotice(LocalPageNotice.current)
            content()
            if (buttons != null && pinned == null) {
                Gap()
                buttons()
            }
        }
        if (pinned != null) {
            Column(Modifier.pageColumn().navigationBarsPadding().padding(horizontal = Dimens.margin, vertical = Dimens.itemGap), content = pinned)
        }
    }
}

@Composable
fun Para(text: String, modifier: Modifier = Modifier, quiet: Boolean = false, top: Dp = 0.dp, color: Color = if (quiet) ReceptorTheme.colors.text2 else ReceptorTheme.colors.text) {
    Text(
        text,
        style = if (quiet) ReceptorTheme.type.small else ReceptorTheme.type.body,
        color = color,
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = top),
    )
}

@Composable
fun Gap(height: Dp = Dimens.section) = Spacer(Modifier.height(height))
