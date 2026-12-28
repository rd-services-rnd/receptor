package app.receptor.module.pin

import app.receptor.uikit.apps.listInstalledApps
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.touch.CoveredTouches
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.modules.pin.PinTarget

internal enum class PinChange(val text: Int) { SAVED(R.string.pin_saved), FORGOTTEN(R.string.pin_forgotten) }

internal enum class PinStart { LIST, LOCK_SCREEN }

@Composable
internal fun PinPages(store: PinStore, touches: CoveredTouches, onLeave: (() -> Unit)?, start: PinStart) {
    if (start == PinStart.LOCK_SCREEN && onLeave != null) {
        val lockScreen = stringResource(R.string.lock_screen)
        SetPinPage(store, PinRoute.SetPin(PinTarget.LOCK_SCREEN, lockScreen), touches, onUp = onLeave, onDone = { onLeave() })
    } else {
        PinListPages(store, touches, onLeave)
    }
}

@Composable
private fun PinListPages(store: PinStore, touches: CoveredTouches, onLeave: (() -> Unit)?) {
    var route by rememberSaveable(stateSaver = PinRoute.saver) { mutableStateOf(PinRoute.Pins) }
    var change by rememberSaveable { mutableStateOf<PinChange?>(null) }
    fun open(next: PinRoute) {
        change = null
        route = next
    }
    fun finishWith(done: PinChange) {
        change = done
        route = PinRoute.Pins
    }
    val list = rememberPinList(store, route)
    BackHandler(enabled = route != PinRoute.Pins) { open(PinRoute.Pins) }
    when (val shown = route) {
        PinRoute.Pins -> PinListPage(list, change, touches, onLeave, ::open)
        PinRoute.ChooseApp -> ChooseAppPage(list?.otherApps, touches, onUp = { open(PinRoute.Pins) }) { open(PinRoute.SetPin(it.packageName, it.label)) }
        is PinRoute.SetPin -> key(shown.target) {
            SetPinPage(store, shown, touches, onUp = { open(PinRoute.Pins) }, onDone = ::finishWith)
        }
    }
}

@Composable
private fun rememberPinList(store: PinStore, route: PinRoute): PinList? {
    val context = LocalContext.current
    val resumed = rememberResumeCount()
    val list by produceState<PinList?>(null, route, resumed) {
        value = withContext(Dispatchers.IO) { PinList.read(store, listInstalledApps(context, PinTarget::isApp)) }
    }
    return list
}
