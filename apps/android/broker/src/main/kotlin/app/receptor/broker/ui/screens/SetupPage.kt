package app.receptor.broker.ui.screens

import app.receptor.uikit.page.hasRoomForPinnedButtons
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.page.BarAction
import app.receptor.uikit.page.TopBar
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
internal fun SetupPage(
    title: String,
    onUp: (() -> Unit)? = null,
    action: BarAction? = null,
    buttons: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val areButtonsPinned = hasRoomForPinnedButtons()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
        TopBar(title, onUp = onUp, action = action, scrolled = scroll.scrolled)
        Column(
            Modifier.weight(1f).verticalScroll(scroll).pageColumn(),
        ) {
            Column(Modifier.padding(start = Dimens.margin, end = Dimens.margin, bottom = Dimens.inset), content = content)
            if (!areButtonsPinned) SetupButtons(buttons)
        }
        if (areButtonsPinned) SetupButtons(buttons)
    }
}

@Composable
private fun SetupButtons(buttons: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.pageColumn().navigationBarsPadding().padding(horizontal = Dimens.margin, vertical = Dimens.stackGap),
    verticalArrangement = Arrangement.spacedBy(Dimens.stackGap),
    horizontalAlignment = Alignment.CenterHorizontally,
    content = buttons,
)
