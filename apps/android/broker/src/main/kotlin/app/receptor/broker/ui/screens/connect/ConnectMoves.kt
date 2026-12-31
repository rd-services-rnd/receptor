package app.receptor.broker.ui.screens.connect

import receptor.core.connect.ConnectStep

internal class ConnectMoves(
    val agentName: String,
    val onUp: () -> Unit,
    val onChange: (ConnectStep.AddClient) -> Unit,
    val onChangeApp: (() -> Unit)?,
    val onManageAddress: (() -> Unit)?,
)

internal class AddingMoves(
    val connect: ConnectMoves,
    val isAddedInApp: Boolean,
    val onAddedInApp: (Boolean) -> Unit,
)
