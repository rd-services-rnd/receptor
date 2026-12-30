package app.receptor.broker.ui

import androidx.annotation.StringRes
import app.receptor.uikit.R as KitR
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import app.receptor.uikit.theme.fadeMotion
import app.receptor.uikit.theme.moveMotion
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.receptor.broker.R

@Composable
fun LearnMore(text: String, modifier: Modifier = Modifier, @StringRes label: Int = R.string.common_learn_more) = LearnMore(modifier, label) {
    Text(text, style = ReceptorTheme.type.small, color = ReceptorTheme.colors.text2)
}

@Composable
fun LearnMore(modifier: Modifier = Modifier, @StringRes label: Int = R.string.common_learn_more, content: @Composable () -> Unit) {
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (isExpanded) KitR.string.common_expanded else KitR.string.common_collapsed)
    val expandLabel = stringResource(KitR.string.common_expand)
    val collapseLabel = stringResource(KitR.string.common_collapse)
    Column(modifier.padding(horizontal = 4.dp)) {
        QuietButton(
            stringResource(label),
            onClick = { isExpanded = !isExpanded },
            modifier = Modifier.semantics {
                stateDescription = state
                if (isExpanded) collapse(collapseLabel) { isExpanded = false; true } else expand(expandLabel) { isExpanded = true; true }
            },
            contentPadding = PaddingValues(vertical = Dimens.itemGap),
        )
        AnimatedVisibility(isExpanded, enter = expandVertically(moveMotion()) + fadeIn(fadeMotion()), exit = shrinkVertically(moveMotion()) + fadeOut(fadeMotion())) {
            Column { content() }
        }
    }
}
