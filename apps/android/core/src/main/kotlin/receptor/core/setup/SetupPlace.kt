package receptor.core.setup

import kotlinx.serialization.Serializable
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInCollection
import receptor.core.remote.ConnectionRef

@Serializable
data class SetupPlace(val attempt: SetupAttempt? = null, val isPutOff: Boolean = false, val waitingQuestion: WaitingQuestion? = null) {
    val question: FirstQuestion? get() = attempt?.question

    val client: ConnectClient? get() = attempt?.client

    val isOnComputer: Boolean get() = attempt?.isOnComputer == true

    fun asking(question: FirstQuestion): SetupPlace = changing { it.asking(question) }

    fun choosing(client: ConnectClient, isAlreadyAdded: Boolean = false): SetupPlace = changing { it.choosing(client, isAlreadyAdded) }

    fun connecting(step: ConnectStep.AddClient): SetupPlace = changing { it.connecting(step) }

    fun goingBy(way: ConnectStep): SetupPlace = changing { it.goingBy(way) }

    fun goingByAccount(): SetupPlace = copy(attempt = attempt?.goingByAccount())

    fun signingInFirst(shown: FirstQuestion?): SetupPlace = changing { it.signingInFirst(shown) }

    fun showing(attempt: SetupAttempt): SetupPlace = copy(attempt = attempt)

    fun findShown(isSetUp: Boolean, connections: List<Connection>): SetupAttempt? = when {
        attempt == null -> SetupAttempt().takeUnless { isSetUp || connections.isNotEmpty() }
        else -> attempt.takeUnless { isPutOff || it.findSignedIn(connections)?.let(SignInCollection::isCollected) == true }
    }

    fun findQuestion(connectionId: String): FirstQuestion? = question ?: waitingQuestion?.takeIf { it.connectionId == connectionId }?.question

    fun choosingApp(connections: List<Connection>, nowMs: Long): SetupPlace {
        val finished = finishingSignedIn(connections)
        val unfinished = finished.attempt?.takeIf { it.isFirstSetUp }?.withoutApp()?.openingFromHome()
        return finished.opening(unfinished ?: SetupAttempt(start = SetupStart.AnotherApp(nowMs)))
    }

    fun reconnecting(connection: Connection, connections: List<Connection>, nowMs: Long): SetupPlace {
        val again = SetupAttempt(start = SetupStart.Reconnect(connection.id, nowMs)).choosing(ConnectClient.fromClientName(connection.clientName), isAlreadyAdded = true)
        return finishingSignedIn(connections).opening(again.moving(toComputer = attempt?.isFor(connection) == true && attempt.isMovedToComputer))
    }

    fun continuing(): SetupPlace = opening((attempt ?: SetupAttempt()).openingFromHome())

    fun puttingOff(): SetupPlace = if (attempt == null) this else continuing().copy(isPutOff = true)

    fun leaving(connections: List<Connection>): SetupPlace = when {
        attempt?.isFirstSetUp == false && attempt.findSignedIn(connections) == null -> ending(waitingQuestion)
        else -> puttingOff()
    }

    fun finishing(connection: Connection): SetupPlace {
        val finished = attempt?.takeIf { it.isFor(connection) } ?: return this
        val start = finished.start
        val waiting = when {
            finished.isFirstSetUp -> finished.question?.let { WaitingQuestion(connection.id, it) }
            start is SetupStart.Reconnect && start.connectionId == waitingQuestion?.connectionId -> waitingQuestion.copy(connectionId = connection.id)
            else -> waitingQuestion
        }
        return ending(waiting)
    }

    fun done(connection: Connection): SetupPlace = ending(finishing(connection).waitingQuestion).forgettingQuestion(connection.id)

    fun findToTell(collected: List<Connection>): Connection? =
        collected.find { attempt?.isFor(it) == true || waitingQuestion?.connectionId == it.id }

    fun settling(connections: List<Connection>, ready: Set<ConnectionRef>?, nowMs: Long): SetupPlace {
        val connected = attempt?.findSignedIn(connections)?.takeIf { SignInCollection.decide(it, ready, nowMs) == SignInCollection.COLLECTED }
        val settled = connected?.let(::finishing) ?: this
        return settled.copy(waitingQuestion = settled.waitingQuestion?.takeIf { it.findConnection(connections) != null })
    }

    fun forgettingQuestion(connectionId: String): SetupPlace =
        if (waitingQuestion?.connectionId == connectionId) copy(waitingQuestion = null) else this

    private fun finishingSignedIn(connections: List<Connection>): SetupPlace = attempt?.findSignedIn(connections)?.let(::finishing) ?: this

    private fun opening(attempt: SetupAttempt) = copy(attempt = attempt, isPutOff = false)

    private fun ending(waitingQuestion: WaitingQuestion?) = SetupPlace(waitingQuestion = waitingQuestion)

    private fun changing(change: (SetupAttempt) -> SetupAttempt) = opening(change(attempt ?: SetupAttempt()))

    fun toJson(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        fun parse(stored: String?, recordFailure: FailureRecorder): SetupPlace {
            if (stored == null) return SetupPlace()
            return runCatching { ReceptorJson.decodeFromString(serializer(), stored) }.getOrElse { SetupPlace().also { recordFailure("Unreadable set-up place") } }
        }
    }
}
