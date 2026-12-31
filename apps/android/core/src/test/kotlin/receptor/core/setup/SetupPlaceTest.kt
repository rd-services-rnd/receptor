package receptor.core.setup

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
        val onComputer = chosen.moving(ConnectClient.CLAUDE, toComputer = true)
        assertEquals(true, onComputer.isOnComputer)
        assertEquals(onComputer, onComputer.choosing(ConnectClient.CLAUDE))
        assertEquals(false, onComputer.choosing(ConnectClient.CHATGPT).isOnComputer)
        assertEquals(chosen, onComputer.moving(ConnectClient.CLAUDE, toComputer = false))
    }

    @Test fun `connecting on a computer is saved with the app on that page`() {
        val moved = SetupPlace().moving(ConnectClient.CLAUDE, toComputer = true)
        assertEquals(ConnectClient.CLAUDE, moved.client)
        assertEquals(true, moved.isOnComputer)
        assertEquals(SetupPlace(), SetupPlace().moving(ConnectClient.CLAUDE, toComputer = false))
        assertEquals(chosen, chosen.moving(ConnectClient.CHATGPT, toComputer = false))
    }

    @Test fun `the browser comes back to the page that opened it`() {
        for (client in ConnectClient.entries) for (isReconnect in listOf(false, true)) {
            val step = ConnectStep.SetUpAddress(client, isReconnect)
            assertEquals(step, asked.signingInFor(step).findSignInReturn())
        }
        assertEquals(ConnectStep.Choose, SetupPlace().signingInFor(ConnectStep.Choose).findSignInReturn())
        assertEquals(ConnectStep.Choose, chosen.signingInFor(ConnectStep.Choose).findSignInReturn())
        assertNull(chosen.signingInFor(ConnectStep.ManageAddress).findSignInReturn())
        assertNull(SetupPlace().signingInFor(ConnectStep.ManageAddress).findSignInReturn())
    }

    @Test fun `signing in from Settings keeps the app and question for later`() {
        val later = chosen.signingInFor(ConnectStep.ManageAddress)
        assertEquals(chosen.attempt, later.attempt)
        assertEquals(chosen, later.choosing(ConnectClient.CLAUDE))
    }

    @Test fun `someone part-way through opens set-up where they left it`() {
        assertEquals(chosen.attempt, chosen.findShown(isSetUp = true, hasAgent = false))
        assertEquals(chosen.attempt, chosen.findShown(isSetUp = false, hasAgent = false))
        assertEquals(SetupAttempt(), SetupPlace().findShown(isSetUp = false, hasAgent = false))
    }

    @Test fun `someone who finished or put set-up off opens Home`() {
        assertNull(SetupPlace().findShown(isSetUp = true, hasAgent = false))
        for (isSetUp in listOf(true, false)) {
            assertNull(chosen.findShown(isSetUp, hasAgent = true))
            assertNull(chosen.puttingOff().findShown(isSetUp, hasAgent = false))
        }
    }

    @Test fun `finish later keeps every choice, and continuing goes back to Home when undone`() {
        for (attempt in listAttempts()) {
            val later = SetupPlace(attempt).puttingOff()
            assertEquals(true, later.isPutOff)
            assertEquals(SetupPlace(attempt.copy(isOpenedFromHome = true)), later.continuing())
        }
        assertEquals(SetupPlace(SetupAttempt(isOpenedFromHome = true)), SetupPlace().continuing())
    }

    @Test fun `the connecting page and the saved choices agree`() {
        for (client in ConnectClient.entries) for (isAlreadyAdded in listOf(false, true)) for (isOnComputer in listOf(false, true)) {
            val step = asked.choosing(client, isAlreadyAdded).moving(client, isOnComputer).attempt!!.toConnectStep(client)
            assertEquals(step, asked.connecting(step).attempt!!.toConnectStep(client))
            assertEquals(isAlreadyAdded, if (client.appHost == null) step.isReconnect else step.saysAdded)
        }
        assertEquals(chosen, chosen.connecting(ConnectStep.AddClient(ConnectClient.CLAUDE, isReconnect = true)))
    }

    @Test fun `an app that only runs on a computer is always connected there`() {
        assertEquals(true, asked.choosing(ConnectClient.CLAUDE_CODE).isOnComputer)
        assertEquals(false, asked.choosing(ConnectClient.OTHER).isOnComputer)
    }

    @Test fun `forgetting the question ends the attempt unless a sign-in still needs its app`() {
        val onComputer = chosen.moving(ConnectClient.CLAUDE, toComputer = true)
        assertEquals(SetupPlace(), onComputer.forgettingQuestion(isSigningIn = false))
        assertEquals(SetupPlace().choosing(ConnectClient.CLAUDE), onComputer.forgettingQuestion(isSigningIn = true))
        assertEquals(SetupPlace(), asked.forgettingQuestion(isSigningIn = true))
    }
}

internal fun listAttempts(): List<SetupAttempt> {
    val questions = listOf(null) + FirstQuestion.entries.map { SetupChoice.Asked(it) }
    val apps = listOf(null) + ConnectClient.entries.map { SetupChoice.App(it) }
    val steps = listOf(emptyList(), listOf(SetupChoice.AlreadyAdded), listOf(SetupChoice.Computer), listOf(SetupChoice.AlreadyAdded, SetupChoice.Computer))
    val attempts = questions.flatMap { question ->
        apps.flatMap { app -> (if (app == null) listOf(emptyList()) else steps).map { SetupAttempt(listOfNotNull(question, app) + it) } }
    }
    return attempts + questions.map { SetupAttempt(listOfNotNull(it, SetupChoice.SignInFirst)) }
}
