package app.receptor.module.pin

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.SecureFlagPolicy
import app.receptor.uikit.fingerprint.Fingerprint
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.sheet.SheetLead
import app.receptor.uikit.touch.CoveredTouchNotice
import app.receptor.uikit.touch.CoveredTouches
import app.receptor.uikit.touch.ignoreCoveredTouches
import receptor.core.catchAndRecordFailure
import receptor.core.modules.pin.PinTarget

@Composable
internal fun ForgetPinSheet(store: PinStore, route: PinRoute.SetPin, fingerprint: Fingerprint, onDismiss: () -> Unit, onForgotten: () -> Unit) {
    val touches = remember { CoveredTouches() }
    var hasFailed by remember { mutableStateOf(false) }
    val forgetPin = stringResource(R.string.forget_pin)
    fun forget() {
        hasFailed = PinLog::recordFailure.catchAndRecordFailure("Could not forget PIN") { store.delete(route.target) }.isFailure
        if (!hasFailed) onForgotten()
    }
    ConfirmSheet(
        title = stringResource(R.string.forget_pin_title),
        action = SheetAction(forgetPin, SheetAction.Kind.FINGERPRINT, dismissOnClick = false, isEnabled = !fingerprint.isAsking) {
            fingerprint.ask(forgetPin, then = ::forget)
        },
        onDismiss = {
            fingerprint.end()
            onDismiss()
        },
        modifier = Modifier.ignoreCoveredTouches(touches),
        securePolicy = SecureFlagPolicy.SecureOn,
    ) {
        CoveredTouchNotice(touches)
        SheetLead(
            if (PinTarget.isApp(route.target)) stringResource(R.string.forget_app_pin, route.name) else stringResource(R.string.forget_lock_screen_pin),
        )
        if (hasFailed) FailureText(R.string.pin_forget_failed)
    }
}
