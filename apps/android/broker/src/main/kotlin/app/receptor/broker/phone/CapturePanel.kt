package app.receptor.broker.phone

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.receptor.broker.ui.countedStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.receptor.broker.R
import app.receptor.uikit.R as KitR
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.pageColumn
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.ReceptorTheme

internal const val COUNTDOWN_SECONDS = 3

@Composable
internal fun CapturePanel(sender: String, count: Int, secondsLeft: Int, onDone: () -> Unit, modifier: Modifier = Modifier) {
    Card(modifier.pageColumn().padding(Dimens.margin)) {
        Text(
            stringResource(R.string.camera_using, sender),
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            style = ReceptorTheme.type.body,
            color = ReceptorTheme.colors.text,
        )
        if (secondsLeft > 0) CountdownText(secondsLeft)
        else if (count > 0) Text(
            countedStringResource(R.string.camera_taken_one, R.string.camera_taken_other, count, count),
            Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
            },
            style = ReceptorTheme.type.title,
            color = ReceptorTheme.colors.text,
        )
        Gap(Dimens.inset)
        OutlinedButton(stringResource(KitR.string.common_done), onDone, Modifier.fillMaxWidth())
    }
}

@Composable
private fun CountdownText(secondsLeft: Int) {
    val line = stringResource(R.string.camera_countdown, secondsLeft)
    val spoken = if (secondsLeft == COUNTDOWN_SECONDS) line else secondsLeft.toString()
    Text(
        line,
        Modifier.clearAndSetSemantics {
            contentDescription = spoken
            liveRegion = LiveRegionMode.Assertive
        },
        style = ReceptorTheme.type.title,
        color = ReceptorTheme.colors.text,
    )
}
