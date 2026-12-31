package app.receptor.broker.ui.screens.connect

import receptor.core.connect.ConnectStep

internal class ConnectMoves(
    val onUp: () -> Unit,
    val onChange: (ConnectStep.AddClient) -> Unit,
    val onChangeApp: (() -> Unit)?,
    val onManageAddress: (() -> Unit)?,
)

internal class AddingMoves(
    val connect: ConnectMoves,
    val isAddedInApp: Boolean,
    val onAddedInApp: (Boolean) -> Unit,
    val tryAgain: (ConnectStep.AddClient) -> Unit,
)
