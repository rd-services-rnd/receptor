package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SetupPlaceTest {
    private val failures = mutableListOf<String>()
    private val asked = SetupPlace().asking(FirstQuestion.RECENT_STEPS)
    private val chosen = asked.choosing(ConnectClient.CLAUDE)
    private val claude = Connection("a", "", "Claude", "", "", createdAt = 10, lastUsedAt = 10)

    @Test fun `every place comes back after Android closes the app`() {
        for (attempt in listAttempts()) for (isPutOff in listOf(false, true)) {
            val place = SetupPlace(attempt, isPutOff)
            assertEquals(place, SetupPlace.parse(place.toJson(), failures::add))
        }
        assertEquals(SetupPlace(), SetupPlace.parse(null, failures::add))
        assertEquals(emptyList(), failures)
    }

    @Test fun `a place this version can't read starts again and is logged`() {
        val unreadable = listOf("", "[]", """{"attempt":{"choices":[{"type":"phone"}]}}""", """{"attempt":{"choices":[{"type":"app","client":"NEW_APP"}]}}""")
        for (stored in unreadable) assertEquals(SetupPlace(), SetupPlace.parse(stored, failures::add), stored)
        assertEquals(unreadable.map { "Unreadable set-up place" }, failures)
    }

    @Test fun `changing the question keeps the app, and changing the app keeps the question`() {
        assertEquals(ConnectClient.CLAUDE, chosen.asking(FirstQuestion.SCREEN_TIME).client)
        assertEquals(FirstQuestion.SCREEN_TIME, chosen.asking(FirstQuestion.SCREEN_TIME).question)
        assertEquals(FirstQuestion.RECENT_STEPS, chosen.choosing(ConnectClient.CHATGPT).question)
        assertEquals(ConnectClient.CHATGPT, chosen.choosing(ConnectClient.CHATGPT).client)
    }

    @Test fun `another app doesn't inherit where the first one was being connected`() {
        val onComputer = chosen.showing(checkNotNull(chosen.attempt).moving(toComputer = true))
        assertEquals(true, onComputer.isOnComputer)
        assertEquals(onComputer, onComputer.choosing(ConnectClient.CLAUDE))
        assertEquals(false, onComputer.choosing(ConnectClient.CHATGPT).isOnComputer)
    }

    @Test fun `someone part-way through opens set-up where they left it`() {
        for (isSetUp in listOf(true, false)) assertEquals(chosen.attempt, chosen.findShown(isSetUp, emptyList()))
        assertEquals(SetupAttempt(), SetupPlace().findShown(isSetUp = false, emptyList()))
    }

    @Test fun `someone who finished or put set-up off opens Home`() {
        assertNull(SetupPlace().findShown(isSetUp = true, emptyList()))
        for (isSetUp in listOf(true, false)) {
            assertNull(SetupPlace().findShown(isSetUp, listOf(claude)))
            assertNull(chosen.findShown(isSetUp, listOf(claude)))
            assertNull(chosen.puttingOff().findShown(isSetUp, emptyList()))
        }
    }

    @Test fun `finish later keeps every choice, and continuing goes back to Home when undone`() {
        for (attempt in listAttempts()) {
            val later = SetupPlace(attempt).puttingOff()
            assertEquals(true, later.isPutOff)
            assertEquals(SetupPlace(attempt.openingFromHome()), later.continuing())
        }
        assertEquals(SetupPlace(SetupAttempt(start = SetupStart.FirstFromHome)), SetupPlace().continuing())
        assertEquals(SetupPlace(), SetupPlace().puttingOff())
    }

    @Test fun `the connecting page and the saved choices agree`() {
        for (client in ConnectClient.entries) for (isAlreadyAdded in listOf(false, true)) for (isOnComputer in listOf(false, true)) {
            val step = asked.choosing(client, isAlreadyAdded).attempt!!.moving(isOnComputer).toConnectStep(client)
            assertEquals(step, asked.connecting(step).attempt!!.toConnectStep(client))
            assertEquals(isAlreadyAdded, if (client.appHost == null) step.isReconnect else step.saysAdded)
        }
        assertEquals(chosen, chosen.connecting(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true)))
    }

    @Test fun `going without an account keeps its place until an account is used after all`() {
        val byWebAddress = chosen.goingBy(ConnectStep.OtherWays).goingBy(ConnectStep.WebAddress)
        assertEquals(byWebAddress.attempt, byWebAddress.findShown(isSetUp = true, emptyList()))
        assertEquals(byWebAddress, byWebAddress.goingBy(ConnectStep.WebAddress))
        assertEquals(chosen, byWebAddress.goingByAccount())
        assertEquals(asked.choosing(ConnectClient.CHATGPT), byWebAddress.choosing(ConnectClient.CHATGPT))
        assertEquals(SetupPlace(), SetupPlace().goingByAccount())
    }

    @Test fun `an app that only runs on a computer is always connected there`() {
        assertEquals(true, asked.choosing(ConnectClient.CLAUDE_CODE).isOnComputer)
        assertEquals(false, asked.choosing(ConnectClient.OTHER).isOnComputer)
    }
}

internal fun listAttempts(): List<SetupAttempt> = (listFirstAttempts() + listLaterAttempts()).let { attempts ->
    attempts + attempts.filterNot { it.isReconnecting }.flatMap { attempt -> listOtherWays(attempt.client != null || attempt.isSigningInFirst).map { attempt.copy(choices = attempt.choices + it) } }
}

private fun listOtherWays(hasSignInPage: Boolean): List<List<SetupChoice>> {
    if (!hasSignInPage) return listOf(listOf(SetupChoice.OtherWay(ConnectStep.LocalAddress)))
    val list = SetupChoice.OtherWay(ConnectStep.OtherWays)
    val ways = listOf(ConnectStep.LocalAddress, ConnectStep.WebAddress, ConnectStep.Tailscale).map { SetupChoice.OtherWay(it) }
    return listOf(listOf(list)) + ways.map { listOf(list, it) }
}

private fun listFirstAttempts(): List<SetupAttempt> {
    val questions = listOf(null) + FirstQuestion.entries.map { SetupChoice.Asked(it) }
    val attempts = questions.flatMap { question -> listAppChoices(SetupChoice.AlreadyAdded).map { SetupAttempt(listOfNotNull(question) + it) } }
    return attempts + questions.map { SetupAttempt(listOfNotNull(it, SetupChoice.SignInFirst)) }
}

private fun listLaterAttempts(): List<SetupAttempt> =
    listAppChoices(SetupChoice.AlreadyAdded).map { SetupAttempt(it, start = SetupStart.AnotherApp(openedAtMs = 20)) } +
        listAppChoices(SetupChoice.FirstTime).filter { it.isNotEmpty() }.map { SetupAttempt(it, start = SetupStart.Reconnect("a", openedAtMs = 20)) }

private fun listAppChoices(added: SetupChoice): List<List<SetupChoice>> {
    val steps = listOf(emptyList(), listOf(added), listOf(SetupChoice.Computer), listOf(added, SetupChoice.Computer))
    return listOf(emptyList<SetupChoice>()) + ConnectClient.entries.flatMap { client -> steps.map { listOf(SetupChoice.App(client)) + it } }
}
