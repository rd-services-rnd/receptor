package app.receptor.module.places.access

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.module.places.PlacesLog
import app.receptor.module.places.R
import app.receptor.uikit.access.AccessRow
import app.receptor.uikit.access.AccessRows
import app.receptor.uikit.access.RefusedAccess
import app.receptor.uikit.access.SettingsPageFailure
import app.receptor.uikit.access.buildAppInfoIntent
import app.receptor.uikit.access.rememberPermissionRequest
import app.receptor.uikit.access.rememberSettingsPage
import app.receptor.uikit.access.toAccessValue
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Page
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.rememberResumeCount
import app.receptor.uikit.theme.Dimens

@Composable
internal fun PlacesPages(onLeave: () -> Unit) {
    val context = LocalContext.current
    val request = rememberPermissionRequest()
    val settings = rememberSettingsPage(PlacesLog::recordFailure)
    val access = remember(rememberResumeCount()) { LocationAccess.get(context) }
    val permissions = access.toNeed().permissions
    val actions = PlacesActions(
        onAllow = { request.ask(permissions) },
        onOpenAppInfo = { settings.open(buildAppInfoIntent(context)) },
        onOpenPhoneLocation = { settings.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) },
        onLeave = onLeave,
    )
    PlacesPage(access, request.isRefused(permissions), actions) { SettingsPageFailure(settings) }
}

internal class PlacesActions(val onAllow: () -> Unit, val onOpenAppInfo: () -> Unit, val onOpenPhoneLocation: () -> Unit, val onLeave: () -> Unit)

@Composable
internal fun PlacesPage(access: LocationAccess, isRefused: Boolean, actions: PlacesActions, failure: @Composable () -> Unit = {}) {
    Page(stringResource(R.string.places_module_title), actions.onLeave) {
        Para(stringResource(R.string.disclosure_places))
        AccessRows(listLocationRows(access))
        val need = access.toNeed()
        if (isRefused) RefusedAccess(listOf(stringResource(R.string.places_refused_step)), actions.onOpenAppInfo, actions.onAllow)
        else NextStep(need, actions)
        failure()
        Para(stringResource(R.string.places_choose_in_receptor), quiet = true, top = Dimens.section)
    }
}

@Composable
private fun NextStep(need: LocationNeed, actions: PlacesActions) = when (need) {
    LocationNeed.LOCATION -> Step(null, R.string.places_allow_location, actions.onAllow)
    LocationNeed.PRECISE -> Step(R.string.places_precise_reason, R.string.places_allow_precise, actions.onAllow)
    LocationNeed.ALL_THE_TIME -> Step(R.string.places_always_reason, R.string.places_allow_always, actions.onAllow)
    LocationNeed.PHONE_LOCATION -> Step(R.string.places_phone_location_off, R.string.places_open_phone_location, actions.onOpenPhoneLocation)
    LocationNeed.NOTHING -> Unit
}

@Composable
private fun Step(reason: Int?, action: Int, onClick: () -> Unit) {
    if (reason != null) Para(stringResource(reason), quiet = true, top = Dimens.labelGap)
    Gap()
    FilledButton(stringResource(action), onClick, Modifier.fillMaxWidth())
}

@Composable
private fun listLocationRows(access: LocationAccess): List<AccessRow> = listOf(
    AccessRow(stringResource(R.string.places_location), toAccessValue(access.hasAny)),
    AccessRow(stringResource(R.string.places_precise), toAccessValue(access.hasPrecise)),
    AccessRow(stringResource(R.string.places_always), toAccessValue(access.hasAllTheTime)),
    AccessRow(
        stringResource(R.string.places_phone_location),
        stringResource(if (access.isPhoneLocationOn) R.string.places_phone_location_is_on else R.string.places_phone_location_is_off),
    ),
)
