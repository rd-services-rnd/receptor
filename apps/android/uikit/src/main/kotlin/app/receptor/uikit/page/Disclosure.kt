package app.receptor.uikit.page

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.receptor.uikit.R
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme

@Composable
fun Disclosure(title: String, modifier: Modifier = Modifier, startsExpanded: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var isExpanded by rememberSaveable { mutableStateOf(startsExpanded) }
    val state = stringResource(if (isExpanded) R.string.common_expanded else R.string.common_collapsed)
    val expandLabel = stringResource(R.string.common_expand)
    val collapseLabel = stringResource(R.string.common_collapse)
    Group(modifier) {
        item {
            ListRow(
                title,
                Modifier.semantics {
                    stateDescription = state
                    if (isExpanded) collapse(collapseLabel) { isExpanded = false; true } else expand(expandLabel) { isExpanded = true; true }
                },
                trailing = Trailing.Disclosure(isExpanded),
                onClick = { isExpanded = !isExpanded },
            )
        }
        if (isExpanded) item {
            Column(
                Modifier.fillMaxWidth().clip(toRowShape(LocalRowPlace.current)).background(ReceptorTheme.colors.surface).padding(Dimens.inset),
                content = content,
            )
        }
    }
}
