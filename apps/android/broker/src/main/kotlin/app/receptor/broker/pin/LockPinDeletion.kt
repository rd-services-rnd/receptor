package app.receptor.broker.pin

import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import receptor.core.catchAndRecordFailureRethrowingCancellation
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinRequest
import receptor.core.modules.pin.PinTarget

internal class LockPinDeletion(
    private val scope: CoroutineScope,
    private val client: ModuleClient,
    private val recordFailure: (String) -> Unit,
) {
    @Volatile private var pending: Job? = null

    @Synchronized
    fun forgetAfterSwitchOff(provider: ModuleEndpoint?, onForgotten: () -> Unit = {}) {
        val previous = pending
        pending = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            previous?.join()
            if (provider == null) {
                recordFailure(FAILURE)
                return@launch
            }
            val forgotten = recordFailure.catchAndRecordFailureRethrowingCancellation(FAILURE) {
                client.call(PinCall.FORGET_PIN, PinRequest.Forget(PinTarget.LOCK_SCREEN), provider)
            }
            if (forgotten.isSuccess) onForgotten()
        }
    }

    fun isPending(): Boolean = pending?.isActive == true

    suspend fun awaitPending() { pending?.join() }

    companion object {
        private const val FAILURE = "Could not forget the module lock-screen PIN"
    }
}
