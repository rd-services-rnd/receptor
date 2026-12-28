package app.receptor.uikit.page

import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.control.QuietEdge
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    top: Dp = Dimens.section,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().padding(top = if (action != null) Dimens.itemGap else top, bottom = if (action != null) 0.dp else Dimens.labelGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = ReceptorTheme.type.section,
            color = ReceptorTheme.colors.accent,
            modifier = Modifier.weight(1f).padding(start = Dimens.unit).semantics { heading() },
        )
        if (action != null && onAction != null) {
            QuietButton(action, onAction, edge = QuietEdge.END)
        }
    }
}
