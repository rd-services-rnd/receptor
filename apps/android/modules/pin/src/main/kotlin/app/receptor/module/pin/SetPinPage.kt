package app.receptor.module.pin

import app.receptor.uikit.fingerprint.openSecurity
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleStartEffect
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.TextLine
import app.receptor.uikit.fingerprint.Fingerprint
import app.receptor.uikit.fingerprint.rememberFingerprint
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.touch.CoveredTouchNotice
import app.receptor.uikit.touch.CoveredTouches
import app.receptor.uikit.touch.ignoreCoveredTouches
import receptor.core.catchAndRecordFailure
import receptor.core.modules.pin.PinLimits
import receptor.core.modules.pin.PinTarget

@Composable
internal fun SetPinPage(store: PinStore, route: PinRoute.SetPin, touches: CoveredTouches, onUp: () -> Unit, onDone: (PinChange) -> Unit) {
    val context = LocalContext.current
    val saved = remember { store.getState(route.target) }
    val record = (saved as? SavedPinState.Saved)?.record
    val isApp = PinTarget.isApp(route.target)
    val label = rememberSaveable { mutableStateOf(record?.label ?: route.name.takeIf(PinLimits::isLabelValid).orEmpty()) }
    val ask = rememberSaveable { mutableStateOf(record?.ask != false) }
    var isForgetting by remember { mutableStateOf(false) }
    val fingerprint = rememberFingerprint(
        PinLog::recordFailure,
        problemSheet = Modifier.ignoreCoveredTouches(touches),
        securePolicy = SecureFlagPolicy.SecureOn,
        openSecurity = { openSecurity(context, PinLog::recordFailure) },
    )
    val first = remember { PinBox(context) }
    val second = remember { PinBox(context) }
    val savePin = stringResource(R.string.save_pin)
    val saving = remember {
        PinSaving(
            form = PinForm(record != null, first, second),
            readChoice = { PinChoice(label.value, isApp && ask.value) },
            isAsking = { fingerprint.isAsking },
            askFingerprint = { onSuccess -> fingerprint.ask(savePin, then = onSuccess) },
            write = { choice, pin ->
                PinLog::recordFailure.catchAndRecordFailure("Could not save PIN") { store.save(route.target, choice.label, choice.ask, pin) }.isSuccess
            },
            onSaved = { onDone(PinChange.SAVED) },
        )
    }
    LifecycleStartEffect(saving) {
        onStopOrDispose { saving.end() }
    }
    Page(if (isApp) stringResource(R.string.app_pin, route.name) else stringResource(R.string.lock_screen_pin), onUp) {
        CoveredTouchNotice(touches)
        if (saved == SavedPinState.Unreadable) {
            Para(stringResource(R.string.pin_unreadable))
            Gap(Dimens.itemGap)
        }
        if (isApp) {
            LabelField(label, saving, enabled = !fingerprint.isAsking) { first.showKeyboard() }
            Gap(Dimens.itemGap)
        }
        PinFields(first, second, saving, hasSavedPin = record != null, enabled = !fingerprint.isAsking)
        if (isApp) WhenAgentNeedsIt(ask, enabled = !fingerprint.isAsking)
        else Para(stringResource(R.string.save_again_note), quiet = true, top = Dimens.itemGap)
        if (saving.problem == PinProblem.NOT_SAVED) FailureText(R.string.pin_save_failed)
        Gap()
        FilledButton(savePin, saving::save, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, enabled = !fingerprint.isAsking)
        if (saved != SavedPinState.None) {
            Gap()
            Group { item { ListRow(stringResource(R.string.forget_pin), enabled = !fingerprint.isAsking) { isForgetting = true } } }
        }
    }
    if (isForgetting) ForgetPinSheet(store, route, fingerprint, onDismiss = { isForgetting = false }) {
        saving.end()
        onDone(PinChange.FORGOTTEN)
    }
}

@Composable
private fun LabelField(label: MutableState<String>, saving: PinSaving, enabled: Boolean, onDone: () -> Unit) {
    var hadFocus by remember { mutableStateOf(false) }
    val invalid = stringResource(R.string.pin_label_invalid, PinLimits.LABEL_MAX_CODE_POINTS)
    TextLine(
        label.value,
        onChange = {
            label.value = it
            saving.onEdited()
        },
        label = stringResource(R.string.label),
        modifier = Modifier.onFocusChanged {
            if (hadFocus && !it.isFocused) saving.onLabelLeft()
            hadFocus = it.isFocused
        },
        enabled = enabled,
        error = invalid.takeIf { saving.problem == PinProblem.LABEL },
        onDone = onDone,
    )
}

@Composable
private fun PinFields(first: PinBox, second: PinBox, saving: PinSaving, hasSavedPin: Boolean, enabled: Boolean) {
    LaunchedEffect(first) { first.showKeyboard() }
    val invalid = stringResource(R.string.pin_invalid, PinLimits.MIN_DIGITS, PinLimits.MAX_DIGITS)
    val differ = stringResource(R.string.pins_differ)
    val length = stringResource(R.string.pin_length, PinLimits.MIN_DIGITS, PinLimits.MAX_DIGITS)
    PinField(
        first,
        stringResource(if (hasSavedPin) R.string.first_new_pin else R.string.first_pin),
        EditorInfo.IME_ACTION_NEXT,
        PinFieldEvents(saving::onEdited, saving::onFirstLeft) { second.view.requestFocus() },
        enabled,
        helper = if (hasSavedPin) stringResource(R.string.keep_saved_pin) else length,
        error = invalid.takeIf { saving.problem == PinProblem.DIGITS },
    )
    PinField(
        second,
        stringResource(if (hasSavedPin) R.string.second_new_pin else R.string.second_pin),
        EditorInfo.IME_ACTION_DONE,
        PinFieldEvents(saving::onEdited, saving::onSecondLeft, saving::save),
        enabled,
        error = differ.takeIf { saving.problem == PinProblem.MISMATCH },
    )
}

@Composable
internal fun FailureText(text: Int) {
    Para(
        stringResource(text),
        Modifier.padding(top = Dimens.itemGap).semantics { liveRegion = LiveRegionMode.Polite },
        color = ReceptorTheme.colors.danger,
    )
}
