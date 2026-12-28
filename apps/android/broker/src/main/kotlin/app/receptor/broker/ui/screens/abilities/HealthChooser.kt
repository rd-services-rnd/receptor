package app.receptor.broker.ui.screens.abilities

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
internal fun rememberHealthChooser(app: BrokerApp): () -> Unit {
    val context = LocalContext.current
    val wanted = remember { HealthRecordTypes.requestedPermissions() }
    val choose = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        val chosen = HealthChoice.toChosenAfterChooser(app.prefs.chosen(AbilityId.HEALTH), granted, Abilities.listHeldHealthPermissions(app))
        app.prefs.setChosen(AbilityId.HEALTH, chosen)
        app.changed()
    }
    return {
        BrokerLog.catchAndRecordFailure("Health permission request failed") { choose.launch(wanted) }.onFailure {
            Toast.makeText(context, context.getString(R.string.abilities_health_install_first), Toast.LENGTH_LONG).show()
        }
    }
}
