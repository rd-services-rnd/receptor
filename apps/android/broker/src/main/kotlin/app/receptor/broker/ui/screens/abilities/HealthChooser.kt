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

@Composable
internal fun rememberHealthChooser(app: BrokerApp): (Set<String>) -> Unit {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val choose = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        val previous = app.prefs.chosen(AbilityId.HEALTH)
        val chosen = if (asked.isEmpty()) HealthChoice.toChosenAfterChooser(previous, granted, Abilities.listHeldHealthPermissions(app))
        else HealthChoice.toChosenAfterAskingFor(previous, granted)
        app.prefs.setChosen(AbilityId.HEALTH, chosen)
        app.changed()
    }
    return { wanted ->
        asked = ArrayList(wanted)
        BrokerLog.catchAndRecordFailure("Health permission request failed") { choose.launch(wanted.ifEmpty { HealthRecordTypes.requestedPermissions() }) }.onFailure {
            Toast.makeText(context, context.getString(R.string.abilities_health_install_first), Toast.LENGTH_LONG).show()
        }
    }
}
