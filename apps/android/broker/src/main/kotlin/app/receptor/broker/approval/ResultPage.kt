package app.receptor.broker.approval

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.receptor.broker.ui.RequestTopBar
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorTheme

private val RESULT_ICON = 40.dp

@Composable
internal fun ResultPage(@DrawableRes icon: Int, tint: Color, heading: String, line: String, onClose: () -> Unit) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
        RequestTopBar(scrolled = scroll.scrolled)
        Column(Modifier.weight(1f).verticalScroll(scroll).pageColumn().padding(Dimens.margin).semantics { liveRegion = LiveRegionMode.Polite }) {
            Icon(icon, tint = tint, size = RESULT_ICON)
            Gap(Dimens.inset)
            Text(heading, Modifier.semantics { heading() }, style = ReceptorTheme.type.title, color = ReceptorTheme.colors.text)
            Gap(Dimens.labelGap)
            Text(line, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text2)
        }
        Column(Modifier.pageColumn().padding(Dimens.margin).navigationBarsPadding()) {
            OutlinedButton(stringResource(KitR.string.common_close), onClose, Modifier.fillMaxWidth())
        }
    }
}
