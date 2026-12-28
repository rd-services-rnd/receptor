package app.receptor.broker.pin

import app.receptor.broker.modules.ModuleClient
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinRequest
import receptor.core.modules.pin.SavedPinList

internal class SavedPins(
    private val client: ModuleClient,
    private val recordFailure: FailureRecorder,
) {
    suspend fun read(): SavedPinList {
        val provider = client.findPinProvider() ?: return SavedPinList.NoProvider
        return recordFailure.catchAndRecordFailureRethrowingCancellation("Could not list saved PINs from the PIN Unlock module") {
            SavedPinList.Listed(client.call(PinCall.LIST_PINS, PinRequest.ListPins, provider).pins)
        }.getOrDefault(SavedPinList.Failed)
    }
}
