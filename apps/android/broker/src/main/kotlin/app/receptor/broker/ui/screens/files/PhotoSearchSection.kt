package app.receptor.broker.ui.screens.files

import android.content.Context
import android.text.format.Formatter
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.ui.LinkedText
import app.receptor.broker.ui.rememberFingerprint
import app.receptor.uikit.page.Group
import app.receptor.uikit.page.ListRow
import app.receptor.uikit.page.SectionLabel
import app.receptor.uikit.page.StatusLine
import app.receptor.uikit.page.Tone
import app.receptor.uikit.page.Trailing
import app.receptor.uikit.sheet.ConfirmDialog
import app.receptor.uikit.sheet.ConfirmSheet
import app.receptor.uikit.sheet.SheetAction
import app.receptor.uikit.theme.Dimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.shared.PhotoSearchAvailability
import receptor.core.shared.PhotoSearchSwitch

@Composable
internal fun PhotoSearchSection(app: BrokerApp, tick: Long, resumed: Int) {
    val context = LocalContext.current
    val fp = rememberFingerprint()
    val scope = rememberCoroutineScope()
    val state = remember(tick, resumed) { app.sharedFiles.owner.getPhotoSearchState() }
    val hasPendingDeletion = remember(tick, resumed) { app.sharedFiles.owner.hasPendingPhotoDeletion() }
    LaunchedEffect(resumed, state.settings) {
        if (state.settings.isAnyOn) withContext(Dispatchers.IO) { app.sharedFiles.owner.refreshPhotoSearch() }
    }
    val indexSizeBytes by produceState(0L, tick, resumed) {
        value = withContext(Dispatchers.IO) { app.sharedFiles.owner.photoIndexSizeBytes() }
    }
    var pendingEnable by remember { mutableStateOf<PhotoSearchSwitch?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    var deleteFailed by remember { mutableStateOf(false) }
    LaunchedEffect(hasPendingDeletion) {
        if (!hasPendingDeletion) deleteFailed = false
    }

    fun changeSearch(change: suspend () -> Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                deleteFailed = !change()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                BrokerLog.recordFailure("Photo search setting change failed")
                deleteFailed = true
            } finally {
                pendingEnable = null
                busy = false
            }
        }
    }

    fun turnOff(switch: PhotoSearchSwitch) = changeSearch { app.sharedFiles.owner.setPhotoSearch(switch, false) }
    fun clearIndex() = changeSearch { app.sharedFiles.owner.clearPhotoIndex() }

    SectionLabel(stringResource(R.string.files_photo_search))
    Group {
        for (switch in PhotoSearchSwitch.entries) {
            item {
                val availability = state.availabilityOf(switch)
                val isUnavailable = availability == PhotoSearchAvailability.UNAVAILABLE
                val isChecked = !isUnavailable && state.settings.isOn(switch)
                val subtitle = when {
                    isUnavailable -> stringResource(R.string.files_photo_search_needs_play)
                    isChecked && availability == PhotoSearchAvailability.PREPARING -> stringResource(R.string.files_photo_search_getting_ready)
                    isChecked && availability == PhotoSearchAvailability.FAILED -> stringResource(R.string.files_photo_search_download_failed)
                    else -> null
                }
                ListRow(
                    stringResource(if (switch == PhotoSearchSwitch.SUBJECT) R.string.files_photo_search_subject else R.string.files_photo_search_text),
                    subtitle = subtitle,
                    enabled = !busy && !isUnavailable,
                    trailing = Trailing.Switch(isChecked) { want ->
                        if (!isUnavailable) {
                            if (want) pendingEnable = switch else turnOff(switch)
                        }
                    },
                )
            }
        }
        if (state.effectiveSettings.isAnyOn || indexSizeBytes > 0L || hasPendingDeletion) {
            item {
                ListRow(
                    stringResource(R.string.files_photo_search_clear),
                    subtitle = when {
                        indexSizeBytes > 0L -> stringResource(R.string.files_photo_search_used, formatSize(context, indexSizeBytes))
                        hasPendingDeletion -> null
                        else -> stringResource(R.string.files_photo_search_empty)
                    },
                    enabled = !busy && (indexSizeBytes > 0L || hasPendingDeletion),
                    onClick = { confirmClear = true },
                )
            }
        }
    }

    if (deleteFailed || hasPendingDeletion) {
        StatusLine(stringResource(R.string.files_photo_search_delete_failed), Tone.Danger, Modifier.padding(top = Dimens.labelGap))
    }

    pendingEnable?.let { switch ->
        val isSubject = switch == PhotoSearchSwitch.SUBJECT
        val askPrompt = stringResource(if (isSubject) R.string.files_photo_search_subject_ask else R.string.files_photo_search_text_ask)
        ConfirmSheet(
            title = stringResource(if (isSubject) R.string.files_photo_search_subject_title else R.string.files_photo_search_text_title),
            action = SheetAction(stringResource(R.string.common_turn_on), SheetAction.Kind.FINGERPRINT, dismissOnClick = false, isEnabled = !busy) {
                fp.ask(askPrompt) {
                    changeSearch { app.sharedFiles.owner.setPhotoSearch(switch, true) }
                }
            },
            onDismiss = { pendingEnable = null },
        ) {
            LinkedText(R.string.files_photo_search_confirm, Modifier.padding(start = Dimens.unit, end = Dimens.unit, top = Dimens.unit))
        }
    }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.files_photo_search_clear_title),
            text = stringResource(
                if (state.effectiveSettings.isAnyOn) R.string.files_photo_search_clear_rebuilds else R.string.files_photo_search_clear_body,
                formatSize(context, indexSizeBytes),
            ),
            action = SheetAction(stringResource(R.string.files_photo_search_clear_action), SheetAction.Kind.DESTRUCTIVE) { clearIndex() },
            onDismiss = { confirmClear = false },
        )
    }
}

private fun formatSize(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)
