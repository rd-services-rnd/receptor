package receptor.core.setup

import kotlin.test.Test
import kotlin.test.assertEquals

class SetupPageTest {
    private fun toExpected(attempt: SetupAttempt?, isSignedIn: Boolean): SetupPage = when {
        attempt == null || attempt.choices.none { it is SetupChoice.Asked } -> SetupPage.QUESTION
        attempt.choices.none { it is SetupChoice.App } -> SetupPage.CHOOSE_APP
        isSignedIn -> SetupPage.CONNECT
        else -> SetupPage.SIGN_IN
    }

    @Test fun `every combination of choices has one page`() {
        val attempts = listOf(null) + listAttempts()
        val pages = attempts.flatMap { attempt ->
            listOf(false, true).map { isSignedIn ->
                SetupPage.decide(attempt, isSignedIn).also { assertEquals(toExpected(attempt, isSignedIn), it, "$attempt $isSignedIn") }
            }
        }
        assertEquals(SetupPage.entries.toSet(), pages.toSet())
    }

    @Test fun `back always reaches an earlier page and ends at the question`() {
        for (attempt in listAttempts()) for (isSignedIn in listOf(false, true)) {
            var place = SetupPlace(attempt)
            var page = SetupPage.decide(attempt, isSignedIn)
            while (page != SetupPage.QUESTION) {
                place = place.goingBack(page)
                val earlier = SetupPage.decide(place.attempt, isSignedIn)
                check(earlier < page) { "Back from $page stayed on $earlier" }
                page = earlier
            }
        }
    }
}
