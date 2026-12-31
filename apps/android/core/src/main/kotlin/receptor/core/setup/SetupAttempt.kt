package receptor.core.setup

import kotlinx.serialization.Serializable
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInPlace
import receptor.core.setup.SetupChoice.AlreadyAdded
import receptor.core.setup.SetupChoice.App
import receptor.core.setup.SetupChoice.Asked
import receptor.core.setup.SetupChoice.Computer
import receptor.core.setup.SetupChoice.SignInFirst

@Serializable
data class SetupAttempt(
    val choices: List<SetupChoice> = emptyList(),
    val shownQuestion: FirstQuestion? = null,
    val isOpenedFromHome: Boolean = false,
) {
    val question: FirstQuestion? get() = choices.firstNotNullOfOrNull { (it as? Asked)?.question }

    val client: ConnectClient? get() = choices.firstNotNullOfOrNull { (it as? App)?.client }

    val isSigningInFirst: Boolean get() = SignInFirst in choices

    val isAlreadyAdded: Boolean get() = AlreadyAdded in choices

    val isOnComputer: Boolean get() = client?.let { SignInPlace.find(it, isOnComputer = Computer in choices || !it.opensOnPhone) } == SignInPlace.COMPUTER

    fun asking(question: FirstQuestion): SetupAttempt =
        copy(choices = listOf(Asked(question)) + choices.filterNot { it is Asked || it == SignInFirst }, shownQuestion = question)

    fun choosing(client: ConnectClient, isAlreadyAdded: Boolean): SetupAttempt {
        if (this.client == client && this.isAlreadyAdded == isAlreadyAdded) return this
        return copy(choices = onlyQuestion() + listOfNotNull(App(client), AlreadyAdded.takeIf { isAlreadyAdded }))
    }

    fun signingInFirst(shown: FirstQuestion?): SetupAttempt = copy(choices = onlyQuestion() + SignInFirst, shownQuestion = shown ?: shownQuestion)

    fun moving(toComputer: Boolean): SetupAttempt = switching(Computer, toComputer)

    fun connecting(step: ConnectStep.AddClient): SetupAttempt {
        val app = if (client == step.client) this else choosing(step.client, isAlreadyAdded = false)
        return app.switching(AlreadyAdded, step.saysAdded || step.isReconnect && step.client.appHost == null).switching(Computer, step.isOnComputer)
    }

    fun toConnectStep(client: ConnectClient) = ConnectStep.AddClient(
        client,
        isReconnect = isAlreadyAdded && client.appHost == null,
        isOnComputer = Computer in choices,
        saysAdded = isAlreadyAdded && client.appHost != null,
    )

    private fun switching(choice: SetupChoice, isOn: Boolean): SetupAttempt =
        if (choice in choices == isOn) this else copy(choices = if (isOn) choices + choice else choices - choice)

    fun withoutApp(): SetupAttempt = copy(choices = onlyQuestion())

    private fun onlyQuestion(): List<SetupChoice> = choices.filterIsInstance<Asked>()
}
