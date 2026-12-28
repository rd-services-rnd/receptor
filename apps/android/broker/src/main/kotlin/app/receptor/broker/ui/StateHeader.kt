package app.receptor.broker.ui

import app.receptor.uikit.control.ReceptorSwitch
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.fadeMotion
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import app.receptor.broker.R

@Composable
fun StateHeader(
    on: Boolean,
    line: String,
    switchLabel: String,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    switchEnabled: Boolean = true,
    title: String = stringResource(if (on) R.string.common_on else R.string.common_paused),
    titleColor: Color = if (on) ReceptorTheme.colors.ok else ReceptorTheme.colors.text2,
    action: (@Composable () -> Unit)? = null,
) {
    val c = ReceptorTheme.colors
    val fade = fadeMotion<Float>()
    Column(modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = Dimens.inset)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Crossfade(title to titleColor, Modifier.weight(1f), animationSpec = fade, label = "state") { (label, color) ->
                Text(
                    label,
                    style = ReceptorTheme.type.state,
                    color = color,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            action?.let {
                it()
                Spacer(Modifier.width(Dimens.stackGap))
            }
            ReceptorSwitch(on, onToggle, Modifier.semantics { contentDescription = switchLabel }, enabled = switchEnabled)
        }
        AnimatedContent(
            line,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            label = "stateLine",
        ) { text ->
            Text(text, style = ReceptorTheme.type.body, color = c.text2)
        }
    }
}
