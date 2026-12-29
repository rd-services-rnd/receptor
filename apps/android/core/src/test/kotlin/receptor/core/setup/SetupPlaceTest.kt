package receptor.core.setup

import receptor.core.connect.ConnectClient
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
}
