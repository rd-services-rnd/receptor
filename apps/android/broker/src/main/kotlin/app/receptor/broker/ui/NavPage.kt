package app.receptor.broker.ui

import app.receptor.uikit.page.BarAction
import app.receptor.uikit.page.Page
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable

@Composable
fun Page(
    title: String,
    nav: Nav,
    action: BarAction? = null,
    state: ScrollState = rememberScrollState(),
    buttons: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = Page(title, onUp = { nav.pop() }, action = action, state = state, buttons = buttons, content = content)
