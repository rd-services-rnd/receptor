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
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import app.receptor.uikit.R
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme

private const val SHORT_PAGE_BIAS = -0.1f

private val ShortPageArrangement = Arrangement.aligned(BiasAlignment.Vertical(SHORT_PAGE_BIAS))

@Composable
fun DecisionPage(
    title: String,
    onUp: (() -> Unit)?,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) = DecisionPage(title, bar = { isScrolled -> UpBar(isScrolled, onUp) }, actions, facts)

@Composable
fun ShortPage(
    title: String,
    onUp: (() -> Unit)?,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) = PlacedPage(title, bar = { isScrolled -> UpBar(isScrolled, onUp) }, ShortPageArrangement, actions, facts)

@Composable
fun DecisionPage(
    title: String,
    bar: @Composable (Boolean) -> Unit,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) = PlacedPage(title, bar, Arrangement.Top, actions, facts)

@Composable
private fun PlacedPage(
    title: String,
    bar: @Composable (Boolean) -> Unit,
    placed: Arrangement.Vertical,
    actions: @Composable ColumnScope.() -> Unit,
    facts: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
        bar(scroll.scrolled)
        Column(
            Modifier.weight(1f).navigationBarsPadding().verticalScroll(scroll).pageColumn().padding(Dimens.margin),
            verticalArrangement = placed,
        ) {
            DecisionHeading(title)
            Gap(Dimens.itemGap)
            facts()
            Gap(Dimens.inset)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.stackGap), content = actions)
        }
    }
}

@Composable
private fun UpBar(isScrolled: Boolean, onUp: (() -> Unit)?) {
    if (onUp == null) return Spacer(Modifier.statusBarsPadding())
    BarFrame(isScrolled, Modifier, start = Dimens.unit) { IconButton(Glyphs.back, stringResource(R.string.common_back), onUp) }
}

@Composable
fun DecisionHeading(text: String) = BoxWithConstraints(Modifier.padding(horizontal = Dimens.unit)) {
    val large = ReceptorTheme.type.pageTitle
    val fits = rememberTextMeasurer().measure(text, large, constraints = constraints.copy(minWidth = 0)).lineCount <= TITLE_LINES
    Text(text, style = if (fits) large else ReceptorTheme.type.title, color = ReceptorTheme.colors.text, modifier = Modifier.semantics { heading() })
}
