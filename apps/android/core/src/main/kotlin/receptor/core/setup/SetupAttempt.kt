package receptor.core.setup

import kotlinx.serialization.Serializable
import receptor.core.auth.Connection
import receptor.core.auth.SignInTargets
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInPlace
import receptor.core.setup.SetupChoice.AlreadyAdded
import receptor.core.setup.SetupChoice.App
import receptor.core.setup.SetupChoice.Asked
import receptor.core.setup.SetupChoice.Computer
import receptor.core.setup.SetupChoice.FirstTime
import receptor.core.setup.SetupChoice.OtherWay
import receptor.core.setup.SetupChoice.SignInFirst

@Serializable
data class SetupAttempt(
    val choices: List<SetupChoice> = emptyList(),
    val shownQuestion: FirstQuestion? = null,
    val start: SetupStart = SetupStart.FirstLaunch,
) {
    val question: FirstQuestion? get() = choices.firstNotNullOfOrNull { (it as? Asked)?.question }

    val client: ConnectClient? get() = choices.firstNotNullOfOrNull { (it as? App)?.client }

    val otherWay: ConnectStep? get() = choices.filterIsInstance<OtherWay>().lastOrNull()?.step

    val isSigningInFirst: Boolean get() = SignInFirst in choices

    val isFirstSetUp: Boolean get() = start == SetupStart.FirstLaunch || start == SetupStart.FirstFromHome

    val isOpenedFromHome: Boolean get() = start != SetupStart.FirstLaunch

    val isReconnecting: Boolean get() = start is SetupStart.Reconnect

    val isAlreadyAdded: Boolean get() = if (isReconnecting) FirstTime !in choices else AlreadyAdded in choices

    internal val asksForAQuestion: Boolean get() = isFirstSetUp && question == null

    val isMovedToComputer: Boolean get() = Computer in choices

    val isOnComputer: Boolean get() = client?.let { SignInPlace.find(it, isOnComputer = isMovedToComputer || !it.opensOnPhone) } == SignInPlace.COMPUTER

    fun asking(question: FirstQuestion): SetupAttempt =
        copy(choices = listOf(Asked(question)) + choices.filterNot { it is Asked || it == SignInFirst }, shownQuestion = question)

    fun choosing(client: ConnectClient, isAlreadyAdded: Boolean): SetupAttempt {
        val app = if (this.client == client) this else copy(choices = onlyQuestion() + App(client))
        return app.addedBefore(isAlreadyAdded)
    }

    fun signingInFirst(shown: FirstQuestion?): SetupAttempt = copy(choices = onlyQuestion() + SignInFirst, shownQuestion = shown ?: shownQuestion)

    fun moving(toComputer: Boolean): SetupAttempt = switching(Computer, toComputer)

    fun goingBy(way: ConnectStep): SetupAttempt = if (way == otherWay) this else copy(choices = choices + OtherWay(way))

    fun goingByAccount(): SetupAttempt = copy(choices = choices.filterNot { it is OtherWay })

    fun connecting(step: ConnectStep.AddClient): SetupAttempt {
        val app = if (client == step.client) this else choosing(step.client, isAlreadyAdded = false)
        return app.addedBefore(step.saysAdded || step.isReconnect && usesReconnectSteps(step.client)).switching(Computer, step.isOnComputer)
    }

    fun toConnectStep(): ConnectStep = otherWay ?: toConnectStep(client ?: ConnectClient.OTHER)

    fun toConnectStep(client: ConnectClient): ConnectStep.AddClient {
        val isReconnect = usesReconnectSteps(client)
        return ConnectStep.AddClient(client, isAlreadyAdded && isReconnect, isOnComputer = isMovedToComputer, saysAdded = isAlreadyAdded && !isReconnect)
    }

    fun findReconnected(connections: List<Connection>): Connection? =
        (start as? SetupStart.Reconnect)?.let { reconnect -> connections.find { it.id == reconnect.connectionId } }

    fun findSignedIn(connections: List<Connection>): Connection? = connections.filter(::isFor).maxByOrNull(SignInTargets::toLastSignInMs)

    fun isFor(connection: Connection): Boolean = isFirstSetUp ||
        SignInTargets.toLastSignInMs(connection) >= start.openedAtMs && isAskedBy(connection.clientName) && takenWay?.isAwaitingSignInFrom(connection.path) != false

    fun isAskedBy(clientName: String): Boolean = takenWay != null || client?.isNamed(clientName) != false

    private val takenWay: ConnectStep? get() = otherWay.takeUnless { it == ConnectStep.OtherWays }

    fun openingFromHome(): SetupAttempt = if (isOpenedFromHome) this else copy(start = SetupStart.FirstFromHome)

    private fun usesReconnectSteps(client: ConnectClient): Boolean = isReconnecting || client.appHost == null

    private fun addedBefore(isAlreadyAdded: Boolean): SetupAttempt =
        if (isReconnecting) switching(FirstTime, !isAlreadyAdded) else switching(AlreadyAdded, isAlreadyAdded)

    private fun switching(choice: SetupChoice, isOn: Boolean): SetupAttempt =
        if (choice in choices == isOn) this else copy(choices = if (isOn) choices + choice else choices - choice)

    fun withoutApp(): SetupAttempt = copy(choices = onlyQuestion())

    private fun onlyQuestion(): List<SetupChoice> = choices.filterIsInstance<Asked>()
}
