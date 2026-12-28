package receptor.core.connect

import receptor.core.auth.SignInPath

object ConnectFlow {
    fun readyDestination(step: ConnectStep, isReady: Boolean): ConnectStep? = when {
        !isReady -> null
        step == ConnectStep.Choose -> ConnectStep.GatewayClient
        else -> when (val action = toAddressAction(step, hasClientStepOnStack = false, isAddressReady = true)) {
            is AddressAction.Next -> ConnectStep.AddClient(action.client, action.isReconnect)
            else -> null
        }
    }

    fun toNextStep(client: ConnectClient, hasAddress: Boolean, isReconnect: Boolean): ConnectStep =
        if (hasAddress) ConnectStep.AddClient(client, isReconnect) else ConnectStep.SetUpAddress(client, isReconnect)

    fun toReconnectStep(clientName: String, path: SignInPath, hasAddress: Boolean): ConnectStep = when (path) {
        SignInPath.WebAddress -> ConnectStep.WebAddress
        is SignInPath.Tailnet -> ConnectStep.Tailscale
        SignInPath.ThisPhone -> ConnectStep.LocalAddress
        SignInPath.ReceptorAddress, SignInPath.Unknown ->
            toNextStep(ConnectClient.fromClientName(clientName), hasAddress, isReconnect = true)
    }

    fun toAddressAction(step: ConnectStep, hasClientStepOnStack: Boolean, isAddressReady: Boolean): AddressAction = when {
        !isAddressReady -> AddressAction.None
        step is ConnectStep.SetUpAddress -> AddressAction.Next(step.client, step.isReconnect)
        step is ConnectStep.ManageAddress && !hasClientStepOnStack -> AddressAction.ConnectAnAgent
        else -> AddressAction.None
    }

}
