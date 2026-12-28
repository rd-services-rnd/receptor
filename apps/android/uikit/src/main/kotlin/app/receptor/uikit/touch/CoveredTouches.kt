package app.receptor.uikit.touch

import android.view.MotionEvent
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.receptor.uikit.R
import app.receptor.uikit.page.BannerTone
import app.receptor.uikit.page.Banner
import app.receptor.uikit.theme.Dimens

private const val COVERED_FLAGS = MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED

internal fun isCovered(eventFlags: Int): Boolean = eventFlags and COVERED_FLAGS != 0

class CoveredTouches {
    var hasIgnoredTouch by mutableStateOf(false)
        private set

    fun shouldIgnore(event: MotionEvent): Boolean = shouldIgnore(event.flags)

    internal fun shouldIgnore(eventFlags: Int): Boolean {
        hasIgnoredTouch = isCovered(eventFlags)
        return hasIgnoredTouch
    }
}

@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.ignoreCoveredTouches(touches: CoveredTouches): Modifier = pointerInteropFilter(onTouchEvent = touches::shouldIgnore)

@Composable
fun CoveredTouchNotice(touches: CoveredTouches) {
    if (!touches.hasIgnoredTouch) return
    Banner(
        stringResource(R.string.common_screen_covered),
        Modifier.padding(top = Dimens.labelGap, bottom = Dimens.itemGap).semantics { liveRegion = LiveRegionMode.Polite },
        text = stringResource(R.string.common_screen_covered_fix),
        tone = BannerTone.Ask,
    )
}
