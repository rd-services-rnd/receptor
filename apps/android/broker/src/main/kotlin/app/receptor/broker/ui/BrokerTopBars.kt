package app.receptor.broker.ui

import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.page.BarFrame
import app.receptor.uikit.page.IconButton
import app.receptor.uikit.page.scrolled
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.tabular
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R
import app.receptor.uikit.R as KitR

@Composable
fun HomeTopBar(onSettings: () -> Unit, modifier: Modifier = Modifier, scrolled: Boolean = false) {
    BarFrame(scrolled, modifier, start = Dimens.margin) {
        Mark(24.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.common_receptor),
            style = ReceptorTheme.type.title,
            color = ReceptorTheme.colors.text,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        IconButton(Glyphs.settings, stringResource(R.string.common_settings), onSettings)
    }
}

@Composable
fun RequestTopBar(
    modifier: Modifier = Modifier,
    onUp: (() -> Unit)? = null,
    position: String? = null,
    scrolled: Boolean = false,
    column: Modifier = Modifier.pageColumn(),
) {
    BarFrame(scrolled, modifier, start = if (onUp == null) Dimens.margin else 4.dp, column = column) {
        if (onUp == null) {
            Mark(24.dp)
            Spacer(Modifier.width(8.dp))
        } else {
            IconButton(Glyphs.back, stringResource(KitR.string.common_back), onUp)
        }
        Text(stringResource(R.string.common_receptor), style = ReceptorTheme.type.smallMedium, color = ReceptorTheme.colors.text, modifier = Modifier.weight(1f))
        if (position != null) {
            Text(
                position,
                style = ReceptorTheme.type.small.tabular(),
                color = ReceptorTheme.colors.text2,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}
