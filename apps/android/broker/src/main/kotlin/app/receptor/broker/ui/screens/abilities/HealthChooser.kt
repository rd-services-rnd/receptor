package app.receptor.broker.ui.screens.abilities

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.PermissionController
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.health.HealthRecordTypes
import app.receptor.broker.R
import receptor.core.abilities.AbilityId
import receptor.core.abilities.HealthChoice

internal fun addHealthChosen(app: BrokerApp, granted: Set<String>) {
    app.prefs.setChosen(AbilityId.HEALTH, HealthChoice.toChosenAfterAskingFor(app.prefs.chosen(AbilityId.HEALTH), granted))
    app.changed()
}

@Composable
internal fun rememberHealthChooser(app: BrokerApp): (Set<String>) -> Unit {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val choose = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        if (asked.isEmpty()) {
            app.prefs.setChosen(AbilityId.HEALTH, HealthChoice.toChosenAfterChooser(app.prefs.chosen(AbilityId.HEALTH), granted, Abilities.listHeldHealthPermissions(app)))
            app.changed()
        } else addHealthChosen(app, granted)
    }
    return { wanted ->
        asked = ArrayList(wanted)
        BrokerLog.catchAndRecordFailure("Health permission request failed") { choose.launch(wanted.ifEmpty { HealthRecordTypes.requestedPermissions() }) }.onFailure {
            Toast.makeText(context, context.getString(R.string.abilities_health_install_first), Toast.LENGTH_LONG).show()
        }
    }
}
