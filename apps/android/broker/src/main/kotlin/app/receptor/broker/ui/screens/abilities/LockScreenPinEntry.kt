package app.receptor.broker.ui.screens.abilities

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.apps.openIntent
import app.receptor.broker.modules.InstalledModules
import app.receptor.broker.modules.ModuleCandidate
import app.receptor.broker.risk.Risks
import app.receptor.broker.ui.rememberSavedPins
import app.receptor.uikit.R as KitR
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.modules.ModuleInterface
import receptor.core.modules.pin.LockScreenPin
import receptor.core.modules.pin.PinEntryPage

private val PIN_INTERFACE = ModuleInterface.Standard.SCREEN_PIN.version

internal class LockScreenPinEntry(private val app: BrokerApp, private val context: Context) {
    var couldNotOpen by mutableStateOf(false)
        private set
    var checks by mutableIntStateOf(0)
        private set

    fun checkAgain() {
        checks++
    }

    fun open() {
        val provider = app.modules.findProvider(PIN_INTERFACE)
        couldNotOpen = provider == null || !openLockScreenPinPage(context, app.modules, provider)
    }

    fun openAfterTurningOn(approved: ModuleCandidate) {
        app.scope.launch(Dispatchers.Main) {
            app.lockPinDeletion.awaitPending()
            val isMissing = withContext(Dispatchers.IO) { LockScreenPin.from(app.savedPins.read()) } != LockScreenPin.SAVED
            val isSameProvider = app.modules.findProvider(PIN_INTERFACE) == approved
            if (isMissing && isSameProvider && Risks.isSwitchedOn(app, Risks.Switch.UNLOCK_PIN)) open()
        }
    }
}

@Composable
internal fun rememberLockScreenPinEntry(app: BrokerApp): LockScreenPinEntry {
    val context = LocalContext.current
    return remember(context) { LockScreenPinEntry(app, context) }
}

@Composable
internal fun rememberLockScreenPin(app: BrokerApp, tick: Long, entry: LockScreenPinEntry): LockScreenPin? =
    rememberSavedPins(app, tick, rememberResumeCount() + entry.checks)?.let(LockScreenPin::from)

@Composable
internal fun LockScreenPinRow(pin: LockScreenPin, couldNotOpen: Boolean, onAdd: () -> Unit, onCheckAgain: () -> Unit) {
    if (pin == LockScreenPin.SAVED) {
        ListRow(
            stringResource(R.string.modules_pin_lock_screen), value = stringResource(R.string.modules_pin_saved), trailing = Trailing.Outside,
            subtitle = if (couldNotOpen) stringResource(R.string.modules_pin_unavailable) else null, subtitleTint = ReceptorTheme.colors.danger, onClick = onAdd,
        )
        return
    }
    val isUnknown = pin == LockScreenPin.UNKNOWN
    ListRow(
        stringResource(if (isUnknown) KitR.string.common_try_again else R.string.modules_pin_add),
        icon = if (isUnknown) Glyphs.warning else Glyphs.plus,
        subtitle = stringResource(
            when {
                isUnknown -> R.string.modules_pin_unknown
                couldNotOpen -> R.string.modules_pin_unavailable
                else -> R.string.modules_pin_missing
            },
        ),
        subtitleTint = if (isUnknown || couldNotOpen) ReceptorTheme.colors.danger else ReceptorTheme.colors.text2,
        onClick = if (isUnknown) onCheckAgain else onAdd,
    )
}

private fun openLockScreenPinPage(context: Context, modules: InstalledModules, provider: ModuleCandidate): Boolean {
    val page = modules.findSettingsActivity(provider)?.let { buildLockScreenPinIntent(provider.packageName, it) }
    val launcher = context.packageManager.getLaunchIntentForPackage(provider.packageName)
    val intents = listOfNotNull(page, launcher)
    return intents.isNotEmpty() && openIntent(context, intents.first(), *intents.drop(1).toTypedArray())
}

private fun buildLockScreenPinIntent(packageName: String, activity: String): Intent =
    Intent(Intent.ACTION_MAIN).setClassName(packageName, activity).putExtra(PinEntryPage.EXTRA, PinEntryPage.LOCK_SCREEN)
