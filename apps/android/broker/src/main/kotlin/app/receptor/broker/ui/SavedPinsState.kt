package app.receptor.broker.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import app.receptor.broker.BrokerApp
import receptor.core.modules.pin.SavedPinList

@Composable
internal fun rememberSavedPins(app: BrokerApp, tick: Long, resumed: Int): SavedPinList? =
    produceState<SavedPinList?>(null, tick, resumed) { value = app.savedPins.read() }.value
