package app.receptor.module.screen.avoid

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.module.screen.R
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.touch.CoveredTouchNotice
import app.receptor.uikit.touch.CoveredTouches

@Composable
internal fun PauseNoticesPage(touches: CoveredTouches, onTurnOn: () -> Unit, onLeave: () -> Unit) {
    Page(stringResource(R.string.pause_notices_title), onLeave) {
        CoveredTouchNotice(touches)
        Para(stringResource(R.string.pause_notice))
        Gap()
        ButtonStack {
            FilledButton(stringResource(R.string.notice_turn_on), onTurnOn, Modifier.fillMaxWidth())
            OutlinedButton(stringResource(R.string.notice_later), onLeave, Modifier.fillMaxWidth())
        }
    }
}

internal fun shouldOfferPauseNotices(isAllowed: Boolean, wasFirstSave: Boolean, canExplainAgain: Boolean): Boolean =
    !isAllowed && (wasFirstSave || canExplainAgain)
