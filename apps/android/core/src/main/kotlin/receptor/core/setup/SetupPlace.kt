package receptor.core.setup

import kotlinx.serialization.Serializable
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion

@Serializable
data class SetupPlace(val attempt: SetupAttempt? = null, val isPutOff: Boolean = false) {
    val question: FirstQuestion? get() = attempt?.question

    val client: ConnectClient? get() = attempt?.client

    val isOnComputer: Boolean get() = attempt?.isOnComputer == true

    fun findSignInReturn(): ConnectStep? {
        val shown = attempt?.takeUnless { isPutOff } ?: return null
        return shown.client?.let { ConnectStep.SetUpAddress(it, shown.isAlreadyAdded) } ?: ConnectStep.Choose.takeIf { shown.isSigningInFirst }
    }

    fun asking(question: FirstQuestion): SetupPlace = changing { it.asking(question) }

    fun choosing(client: ConnectClient, isAlreadyAdded: Boolean = false): SetupPlace = changing { it.choosing(client, isAlreadyAdded) }

    fun moving(client: ConnectClient, toComputer: Boolean): SetupPlace = when {
        this.client == client -> copy(attempt = attempt?.moving(toComputer))
        toComputer -> choosing(client).moving(client, toComputer = true)
        else -> this
    }

    fun signingInFor(step: ConnectStep): SetupPlace = when (step) {
        is ConnectStep.SetUpAddress -> choosing(step.client, step.isReconnect)
        ConnectStep.Choose -> signingInFirst(shown = null)
        else -> copy(isPutOff = attempt != null)
    }

    fun findShown(isSetUp: Boolean, hasAgent: Boolean): SetupAttempt? = when {
        hasAgent || isPutOff -> null
        attempt == null -> SetupAttempt().takeUnless { isSetUp }
        else -> attempt
    }

    fun puttingOff(): SetupPlace = SetupPlace(openedFromHome(), isPutOff = true)

    fun continuing(): SetupPlace = SetupPlace(openedFromHome())

    fun showing(attempt: SetupAttempt): SetupPlace = copy(attempt = attempt)

    fun connecting(step: ConnectStep.AddClient): SetupPlace = changing { it.connecting(step) }

    fun signingInFirst(shown: FirstQuestion?): SetupPlace = changing { it.signingInFirst(shown) }

    fun forgettingQuestion(isSigningIn: Boolean): SetupPlace {
        val app = client?.takeIf { isSigningIn } ?: return SetupPlace()
        return copy(attempt = SetupAttempt().choosing(app, attempt?.isAlreadyAdded == true))
    }

    fun toJson(): String = ReceptorJson.encodeToString(serializer(), this)

    private fun changing(change: (SetupAttempt) -> SetupAttempt) = SetupPlace(change(attempt ?: SetupAttempt()))

    private fun openedFromHome() = (attempt ?: SetupAttempt()).copy(isOpenedFromHome = true)

    companion object {
        fun parse(stored: String?, recordFailure: FailureRecorder): SetupPlace {
            if (stored == null) return SetupPlace()
            return runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrElse { SetupPlace().also { recordFailure("Unreadable set-up place") } }
        }
    }
}
