package app.receptor.broker.upgrade

import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInPlace
import receptor.core.setup.PhoneLink
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupFacts
import receptor.core.setup.SetupPage
import receptor.core.setup.SetupPlace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SaveSetupPlaceTest {
    private val failures = mutableListOf<String>()
    private val questions = mapOf(
        "recent_pets" to FirstQuestion.RECENT_PETS, "recent_steps" to FirstQuestion.RECENT_STEPS,
        "screen_time" to FirstQuestion.SCREEN_TIME, "help_me_choose" to FirstQuestion.HELP_ME_CHOOSE,
    )
    private val returns = ConnectClient.entries.flatMap { client -> listOf(false, true).map { "${client.name}:$it" } } + listOf("choose", "manage_address", null)

    private fun move(rows: SetupRows): SetupPlace = SetupPlace.parse(rows.toPlace(failures::add)) { error("$rows became unreadable") }

    @Test fun `every point of set-up keeps its question, its app and where it was being connected`() {
        for (question in listOf(null) + questions.keys) for (signInReturn in returns) for (flags in 0 until 8) {
            val rows = SetupRows(question, signInReturn, isOnComputer = flags and 1 != 0, isSetupDone = flags and 2 != 0, isSigningIn = flags and 4 != 0)
            val place = move(rows)
            val client = ConnectClient.entries.find { it.name == signInReturn?.substringBefore(':') }
            assertEquals(question?.let(questions::getValue), place.question, "$rows")
            assertEquals(client, place.client, "$rows")
            assertEquals(client?.let { SignInPlace.find(it, rows.isOnComputer || !it.opensOnPhone) } == SignInPlace.COMPUTER, place.isOnComputer, "$rows")
        }
        assertEquals(emptyList(), failures)
    }

    @Test fun `a sign-in open in the browser still comes back to the page that opened it`() {
        for (isSetupDone in listOf(false, true)) {
            for (client in ConnectClient.entries) for (isReconnect in listOf(false, true)) {
                val rows = SetupRows("recent_pets", "${client.name}:$isReconnect", isSetupDone = isSetupDone, isSigningIn = true)
                assertEquals(ConnectStep.SetUpAddress(client, isReconnect), move(rows).findSignInReturn())
            }
            assertEquals(ConnectStep.Choose, move(SetupRows(null, "choose", isSetupDone = isSetupDone, isSigningIn = true)).findSignInReturn())
            assertNull(move(SetupRows("recent_pets", "manage_address", isSetupDone = isSetupDone, isSigningIn = true)).findSignInReturn())
        }
    }

    @Test fun `someone who stopped before signing in reopens on the same page`() {
        fun findPage(rows: SetupRows) = SetupFacts(move(rows).attempt ?: SetupAttempt(), PhoneLink.SIGNED_OUT).page
        assertEquals(SetupPage.QUESTION, findPage(SetupRows()))
        assertEquals(SetupPage.CHOOSE_APP, findPage(SetupRows("recent_pets")))
        assertEquals(SetupPage.SIGN_IN, findPage(SetupRows("recent_pets", "CLAUDE:false")))
    }

    @Test fun `someone already on Home isn't pulled back into set-up`() {
        assertEquals(true, move(SetupRows("recent_pets", "CLAUDE:false", isSetupDone = true)).isPutOff)
        assertEquals(false, move(SetupRows("recent_pets", "CLAUDE:false")).isPutOff)
    }

    @Test fun `someone who finished set-up gets no saved place`() {
        assertNull(SetupRows(isSetupDone = true).toPlace(failures::add))
        assertNull(SetupRows(signInReturn = "manage_address", isSetupDone = true).toPlace(failures::add))
    }

    @Test fun `a value no version wrote is dropped and logged, and the rest is kept`() {
        assertEquals(ConnectClient.CHATGPT, move(SetupRows("same_job", "CHATGPT:false")).client)
        assertEquals(FirstQuestion.RECENT_PETS, move(SetupRows("recent_pets", "GEMINI:false")).question)
        assertEquals(List(2) { "Unknown set-up choice during upgrade" }, failures)
    }
}
