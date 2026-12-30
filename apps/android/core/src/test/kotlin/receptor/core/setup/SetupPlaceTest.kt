package receptor.core.setup

import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SetupPlaceTest {
    private val failures = mutableListOf<String>()
    private val places = listOf(SetupPlace.Question, SetupPlace.EverythingItCanDo, SetupPlace.WhichApp, SetupPlace.WhereItRuns) +
        ConnectClient.entries.map { SetupPlace.SignIn(it) }

    private fun listBack(from: SetupPlace) = generateSequence(from) { it.previous() }.toList()

    @Test fun `every page comes back after Android closes the app`() {
        for (place in places) assertEquals(place, SetupPlace.parse(place.toJson(), failures::add))
        assertTrue(failures.isEmpty())
    }

    @Test fun `a page this version doesn't have starts at the question and is logged`() {
        for (saved in listOf("PHONE", "{}", """{"type":"share"}""", """{"type":"sign_in","client":"NEW_APP"}""")) {
            assertEquals(SetupPlace.Question, SetupPlace.parse(saved, failures::add), saved)
        }
        assertEquals(List(4) { "Unreadable set-up page" }, failures)
    }

    @Test fun `back from every page ends at the question`() {
        for (place in places) assertEquals(SetupPlace.Question, listBack(place).last())
        assertEquals(listOf(SetupPlace.SignIn(ConnectClient.CLAUDE), SetupPlace.WhichApp, SetupPlace.Question), listBack(SetupPlace.SignIn(ConnectClient.CLAUDE)))
        assertEquals(
            listOf(SetupPlace.SignIn(ConnectClient.OTHER), SetupPlace.WhereItRuns, SetupPlace.WhichApp, SetupPlace.Question),
            listBack(SetupPlace.SignIn(ConnectClient.OTHER)),
        )
        assertEquals(listOf(SetupPlace.EverythingItCanDo, SetupPlace.Question), listBack(SetupPlace.EverythingItCanDo))
    }

    @Test fun `going back after signing in shows the apps, not the sign-in page again`() {
        assertEquals(SetupPlace.WhichApp, SetupPlace.SignIn(ConnectClient.CLAUDE).skipSignIn(isDone = true))
        assertEquals(SetupPlace.WhereItRuns, SetupPlace.SignIn(ConnectClient.OTHER).skipSignIn(isDone = true))
        assertEquals(SetupPlace.SignIn(ConnectClient.CLAUDE), SetupPlace.SignIn(ConnectClient.CLAUDE).skipSignIn(isDone = false))
        for (place in places.filterNot { it is SetupPlace.SignIn }) assertEquals(place, place.skipSignIn(isDone = true))
    }

    @Test fun `set-up reopens at the furthest page the saved question and app allow`() {
        assertEquals(SetupPlace.Question, SetupPlace.resume(null, null))
        assertEquals(SetupPlace.Question, SetupPlace.resume(null, ConnectClient.CLAUDE))
        assertEquals(SetupPlace.WhichApp, SetupPlace.resume(FirstQuestion.RECENT_PETS, null))
        assertEquals(SetupPlace.SignIn(ConnectClient.CHATGPT), SetupPlace.resume(FirstQuestion.HELP_ME_CHOOSE, ConnectClient.CHATGPT))
    }
}
