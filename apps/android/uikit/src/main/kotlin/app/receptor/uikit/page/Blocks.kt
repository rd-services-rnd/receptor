package app.receptor.uikit.page

import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import app.receptor.uikit.control.Pill
import app.receptor.uikit.control.TonalButton
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.fadeMotion
import app.receptor.uikit.theme.tabular
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.R

enum class Tone(val needsAttention: Boolean) { Ok(false), Ask(true), Danger(true) }

@Composable
private fun Tone.colour(): Color = when (this) {
    Tone.Ok -> ReceptorTheme.colors.ok
    Tone.Ask -> ReceptorTheme.colors.ask
    Tone.Danger -> ReceptorTheme.colors.danger
}

data class BannerAction(val text: String, val onClick: () -> Unit)

@Composable
fun Banner(
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    tone: BannerTone = BannerTone.Ask,
    icon: Int = tone.glyph,
    actions: List<BannerAction> = emptyList(),
) {
    val c = ReceptorTheme.colors
    val colours = tone.toColours()
    Row(
        modifier
            .fillMaxWidth()
            .clip(ReceptorShapes.group)
            .background(colours.fill)
            .border(1.dp, colours.edge, ReceptorShapes.group)
            .padding(Dimens.inset),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(icon, tint = colours.edge)
        Column(Modifier.weight(1f)) {
            Text(title, style = ReceptorTheme.type.bodyMedium, color = c.text)
            if (text != null) Text(text, style = ReceptorTheme.type.small, color = c.text)
            BannerActions(actions, Modifier.padding(top = Dimens.unit))
        }
    }
}

@Composable
fun BannerActions(actions: List<BannerAction>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    val shown = actions.take(2)
    FlowRow(
        modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.stackGap, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(Dimens.stackGap),
    ) {
        shown.drop(1).forEach { Pill(it.text, it.onClick, isFilled = false) }
        Pill(shown.first().text, shown.first().onClick, isFilled = true)
    }
}

@Composable
fun Band(text: String, modifier: Modifier = Modifier) {
    val ask = ReceptorTheme.colors.ask
    Row(modifier.padding(top = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(4.dp, 20.dp).background(ask, RoundedBar))
        Spacer(Modifier.width(10.dp))
        Text(
            text.uppercase(Locale.UK),
            style = ReceptorTheme.type.smallMedium.copy(letterSpacing = 0.6.sp),
            color = ask,
        )
    }
}

private val RoundedBar = androidx.compose.foundation.shape.RoundedCornerShape(2.dp)

@Composable
fun CodeBlock(text: String, modifier: Modifier = Modifier) {
    SelectionContainer(modifier.fillMaxWidth()) {
        Text(
            text,
            style = ReceptorTheme.type.mono,
            color = ReceptorTheme.colors.text,
            modifier = Modifier.clip(ReceptorShapes.code).background(ReceptorTheme.colors.surface).padding(12.dp).fillMaxWidth(),
        )
    }
}

@Composable
fun QuoteBlock(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = ReceptorTheme.type.body,
        color = ReceptorTheme.colors.text,
        modifier = modifier.fillMaxWidth().clip(ReceptorShapes.code).background(ReceptorTheme.colors.surface).padding(12.dp),
    )
}

data class Step(val text: String, val done: Boolean = false, val action: String? = null, val onAction: (() -> Unit)? = null, val actionEnabled: Boolean = true)

@Composable
fun StepNumber(n: Int, done: Boolean = false) {
    val c = ReceptorTheme.colors
    val size = with(LocalDensity.current) { 24.sp.toDp() }
    Box(Modifier.size(size).background(c.tonal, CircleShape), contentAlignment = Alignment.Center) {
        Crossfade(done, animationSpec = fadeMotion(), label = "step") { d ->
            if (d) Icon(Glyphs.tick, tint = c.ok, size = 18.dp, contentDescription = stringResource(R.string.common_done))
            else Text("$n", style = ReceptorTheme.type.smallMedium.tabular(), color = c.onTonal)
        }
    }
}

@Composable
fun Steps(steps: List<Step>, modifier: Modifier = Modifier) {
    val c = ReceptorTheme.colors
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        steps.forEachIndexed { i, step ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                StepNumber(i + 1, step.done)
                Spacer(Modifier.width(16.dp))
                Text(step.text, style = ReceptorTheme.type.body, color = c.text, modifier = Modifier.weight(1f))
                if (step.action != null && step.onAction != null) {
                    Spacer(Modifier.width(8.dp))
                    Pill(step.action, step.onAction, enabled = step.actionEnabled)
                }
            }
        }
    }
}

@Composable
fun ProgressBar(progress: () -> Float, modifier: Modifier = Modifier, colour: Color = ReceptorTheme.colors.accent) {
    val bar by animateColorAsState(colour, fadeMotion(), label = "progress")
    LinearProgressIndicator(
        progress = { progress().coerceIn(0f, 1f) },
        modifier = modifier.fillMaxWidth().clearAndSetSemantics {},
        color = bar,
        drawStopIndicator = {},
    )
}

val LocalSpinnerProgress = staticCompositionLocalOf<Float?> { null }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Spinner(modifier: Modifier = Modifier) {
    val progress = LocalSpinnerProgress.current
    val size = modifier.size(Dimens.icon)
    if (progress == null) LoadingIndicator(size) else LoadingIndicator(progress = { progress }, modifier = size)
}

@Composable
fun WorkingRow(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier.padding(start = Dimens.unit).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Dimens.itemGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spinner()
        Text(text, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text2)
    }
}

@Composable
fun StatusLine(text: String, tone: Tone, modifier: Modifier = Modifier, inRow: Boolean = false) {
    val style = if (inRow) ReceptorTheme.type.bodyMedium else ReceptorTheme.type.small
    if (!tone.needsAttention) {
        val color = if (inRow) ReceptorTheme.colors.text else ReceptorTheme.colors.text2
        Text(text, style = style, color = color, modifier = modifier)
        return
    }
    val state = stringResource(if (tone == Tone.Danger) R.string.settings_report_problem else R.string.settings_report_attention)
    Row(modifier.semantics(mergeDescendants = true) {
        stateDescription = state
    }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(tone.colour(), CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, style = style, color = ReceptorTheme.colors.text)
    }
}

@Composable
fun EmptyState(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(text, style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text2)
        if (action != null && onAction != null) TonalButton(action, onAction)
    }
}
