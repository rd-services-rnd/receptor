package receptor.core.setup

import kotlinx.serialization.Serializable
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.setup.SetupChoice.AlreadyAdded
import receptor.core.setup.SetupChoice.App
import receptor.core.setup.SetupChoice.Asked
import receptor.core.setup.SetupChoice.Computer
import receptor.core.setup.SetupChoice.SignInFirst

@Serializable
data class SetupAttempt(val choices: List<SetupChoice> = emptyList()) {
    val question: FirstQuestion? get() = choices.firstNotNullOfOrNull { (it as? Asked)?.question }

    val client: ConnectClient? get() = choices.firstNotNullOfOrNull { (it as? App)?.client }

    val isSigningInFirst: Boolean get() = SignInFirst in choices

    val isAlreadyAdded: Boolean get() = AlreadyAdded in choices

    val isOnComputer: Boolean get() = Computer in choices

    fun asking(question: FirstQuestion): SetupAttempt = SetupAttempt(listOf(Asked(question)) + choices.filterNot { it is Asked || it == SignInFirst })

    fun choosing(client: ConnectClient, isAlreadyAdded: Boolean): SetupAttempt {
        if (this.client == client && this.isAlreadyAdded == isAlreadyAdded) return this
        return SetupAttempt(onlyQuestion().choices + listOfNotNull(App(client), AlreadyAdded.takeIf { isAlreadyAdded }))
    }

    fun signingInFirst(): SetupAttempt = SetupAttempt(onlyQuestion().choices + SignInFirst)

    fun moving(toComputer: Boolean): SetupAttempt = SetupAttempt(choices - Computer + listOfNotNull(Computer.takeIf { toComputer }))

    fun onlyQuestion(): SetupAttempt = SetupAttempt(choices.filterIsInstance<Asked>())

    internal fun without(choice: (SetupChoice) -> Boolean): SetupAttempt? = SetupAttempt(choices.filterNot(choice)).takeIf { it.choices.isNotEmpty() }
}
