package app.receptor.broker.screen

import app.receptor.broker.modules.ModuleClient
import receptor.core.FailureRecorder
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenRequest
import receptor.core.modules.screen.ScreenSetup

internal class ScreenSetupReader(
    private val client: ModuleClient,
    private val recordFailure: FailureRecorder,
) {
    suspend fun read(): ScreenSetup =
        recordFailure.catchAndRecordFailureRethrowingCancellation("Could not read the Screen module's setup status") {
            ScreenSetup.from(client.call(ScreenCall.SETUP_STATUS, ScreenRequest.Empty).value.avoidList)
        }.getOrDefault(ScreenSetup.UNKNOWN)
}
