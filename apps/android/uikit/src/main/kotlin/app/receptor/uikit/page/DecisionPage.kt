package app.receptor.uikit.page

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import app.receptor.uikit.R
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme

val LocalPageAction = compositionLocalOf<BarAction?> { null }

val LocalPageNotice = compositionLocalOf<(@Composable () -> Unit)?> { null }

@Composable
fun DecisionPage(
    title: String,
    onUp: (() -> Unit)?,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) = PlacedPage(title, bar = { isScrolled -> UpBar(isScrolled, onUp) }, Arrangement.Top, actions, facts)

@Composable
fun ShortPage(
    title: String,
    onUp: (() -> Unit)?,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) = PlacedPage(title, bar = { isScrolled -> UpBar(isScrolled, onUp) }, ShortPageArrangement, actions, facts)

@Composable
fun SpreadPage(
    title: String,
    bar: @Composable (Boolean) -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) = PlacedPage(title, bar, SpreadPageArrangement, actions, facts)

@Composable
private fun PlacedPage(
    title: String,
    bar: @Composable (Boolean) -> Unit,
    placed: Arrangement.Vertical,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val notice = LocalPageNotice.current
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
        bar(scroll.scrolled)
        Column(
            Modifier.weight(1f).navigationBarsPadding().verticalScroll(scroll).pageColumn().padding(Dimens.margin),
            verticalArrangement = if (notice == null) placed else Arrangement.Top,
        ) {
            PageNotice(notice)
            DecisionHeading(title)
            Gap(Dimens.itemGap)
            facts()
            Gap(Dimens.inset)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.stackGap), content = actions)
        }
    }
}

@Composable
internal fun PageNotice(notice: (@Composable () -> Unit)?) {
    if (notice == null) return
    notice()
    Gap(Dimens.inset)
}

@Composable
private fun UpBar(isScrolled: Boolean, onUp: (() -> Unit)?) {
    val action = LocalPageAction.current
    if (onUp == null && action == null) return Spacer(Modifier.statusBarsPadding())
    BarFrame(isScrolled, Modifier, start = Dimens.unit) {
        onUp?.let { IconButton(Glyphs.back, stringResource(R.string.common_back), it) }
        Spacer(Modifier.weight(1f))
        action?.let { QuietButton(it.label, it.onClick) }
    }
}

@Composable
fun DecisionHeading(text: String) = BoxWithConstraints(Modifier.padding(horizontal = Dimens.unit)) {
    val large = ReceptorTheme.type.pageTitle
    val fits = rememberTextMeasurer().measure(text, large, constraints = constraints.copy(minWidth = 0)).lineCount <= TITLE_LINES
    Text(text, style = (if (fits) large else ReceptorTheme.type.title).copy(lineBreak = LineBreak.Heading), color = ReceptorTheme.colors.text, modifier = Modifier.semantics { heading() })
}
