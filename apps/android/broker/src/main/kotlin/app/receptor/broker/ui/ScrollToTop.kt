package app.receptor.broker.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.drop

@Composable
internal fun ScrollToTopOnReselect(nav: Nav, scrollToTop: suspend () -> Unit) {
    val scrollToTopNow by rememberUpdatedState(scrollToTop)
    LaunchedEffect(nav) {
        snapshotFlow { nav.tabReselections }.drop(1).collect { scrollToTopNow() }
    }
}

internal suspend fun ScrollState.animateScrollToTop() = animateScrollTo(0)
