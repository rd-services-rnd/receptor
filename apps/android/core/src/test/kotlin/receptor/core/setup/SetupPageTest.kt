package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.connect.ConnectClient
import receptor.core.connect.ConnectStep
import receptor.core.connect.FirstQuestion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import receptor.core.connect.SignInCollection

class SetupPageTest {
    private val asked = SetupAttempt().asking(FirstQuestion.RECENT_STEPS)
    private val chosen = asked.choosing(ConnectClient.CLAUDE, isAlreadyAdded = false)

    private val signedIn = Connection("a", "", "Claude", "", "", createdAt = 10, lastUsedAt = 10, path = SignInPath.ReceptorAddress)

    private fun toExpected(facts: SetupFacts): SetupPage {
        when (facts.signIn?.collection) {
            SignInCollection.WAITING -> return if (facts.isPaused) SetupPage.PAUSED else SetupPage.FINISH
            SignInCollection.MISSED -> return SetupPage.NOT_FINISHED
            SignInCollection.COLLECTED, SignInCollection.UNREPORTED -> return SetupPage.CONNECTED
            null -> Unit
        }
        val way = facts.attempt.choices.filterIsInstance<SetupChoice.OtherWay>().lastOrNull()?.step
        if (way != null) return when {
            facts.needsTerms -> SetupPage.TERMS
            way == ConnectStep.OtherWays -> SetupPage.OTHER_WAYS
            facts.isPaused -> SetupPage.PAUSED
            facts.needsAccess -> SetupPage.GIVE_ACCESS
            else -> SetupPage.OTHER_WAY
        }
        val hasApp = facts.attempt.choices.any { it is SetupChoice.App }
        val isSigningInFirst = SetupChoice.SignInFirst in facts.attempt.choices && facts.link != PhoneLink.READY
        if (!hasApp && !isSigningInFirst) return if (facts.attempt.start != SetupStart.FirstLaunch || facts.attempt.choices.any { it is SetupChoice.Asked }) SetupPage.CHOOSE_APP else SetupPage.QUESTION
        return listOf(
            SetupPage.PAUSED to facts.isPaused,
            SetupPage.SIGN_IN to (facts.link == PhoneLink.SIGNED_OUT),
            SetupPage.LINK to (facts.link == PhoneLink.WORKING),
            SetupPage.GIVE_ACCESS to facts.needsAccess,
            SetupPage.OFFER_NOTICES to (facts.areNoticesUndecided && facts.attempt.start !is SetupStart.Reconnect),
        ).firstOrNull { it.second }?.first ?: SetupPage.CONNECT
    }

    @Test fun `every combination of saved facts has one page`() {
        val pages = listFacts().map { facts -> facts.page.also { assertEquals(toExpected(facts), it, "$facts") } }
        assertEquals(SetupPage.entries.toSet(), pages.toSet())
    }

    @Test fun `back always undoes one choice and ends where set-up was opened`() {
        for (start in listFacts().filter { it.signIn == null }) {
            var facts = start
            while (true) {
                val earlier = facts.goBack() ?: break
                assertTrue(earlier.choices.size < facts.attempt.choices.size, "Back changed nothing on ${facts.page}: $start")
                facts = facts.copy(attempt = earlier)
            }
            when (start.attempt.start) {
                SetupStart.FirstLaunch, SetupStart.FirstFromHome -> assertEquals(SetupPage.QUESTION, facts.page, "$start")
                is SetupStart.AnotherApp -> assertEquals(SetupPage.CHOOSE_APP, facts.page, "$start")
                is SetupStart.Reconnect -> assertEquals(start.attempt.client, facts.attempt.client, "$start")
            }
        }
    }

    @Test fun `the page beneath is the page that Back shows`() {
        for (facts in listFacts()) {
            val stops = facts.stops
            assertEquals(facts, stops.last())
            assertEquals(stops.dropLast(1).lastOrNull()?.page, facts.goBack()?.let { facts.copy(attempt = it).page }, "$facts")
        }
    }

    @Test fun `back skips the steps that are finished`() {
        for (needsAccess in listOf(true, false)) for (areNoticesUndecided in listOf(true, false)) {
            val facts = SetupFacts(chosen, PhoneLink.READY, needsAccess = needsAccess, areNoticesUndecided = areNoticesUndecided)
            assertEquals(asked, facts.goBack())
        }
    }

    @Test fun `back undoes a computer or an app that was already added`() {
        for (step in listOf(chosen.moving(toComputer = true), chosen.choosing(ConnectClient.CLAUDE, isAlreadyAdded = true))) {
            assertEquals(chosen, SetupFacts(step, PhoneLink.READY).goBack())
            assertEquals(asked, SetupFacts(step, PhoneLink.SIGNED_OUT).goBack())
        }
    }

    @Test fun `signing in first comes back to the first page with its question kept`() {
        val signingIn = SetupAttempt().signingInFirst(FirstQuestion.SCREEN_TIME)
        assertEquals(listOf(SetupPage.SIGN_IN, SetupPage.LINK, SetupPage.QUESTION), PhoneLink.entries.map { SetupFacts(signingIn, it).page })
        val signedIn = SetupFacts(signingIn, PhoneLink.READY)
        assertNull(signedIn.goBack())
        assertEquals(FirstQuestion.SCREEN_TIME, signedIn.attempt.shownQuestion)
    }

    @Test fun `an app chosen before the question was asked keeps its place`() {
        val attempt = SetupAttempt().choosing(ConnectClient.CHATGPT, isAlreadyAdded = false)
        assertEquals(SetupPage.LINK, SetupFacts(attempt, PhoneLink.WORKING).page)
    }

    @Test fun `going without an account comes back to the same page, one choice at a time`() {
        val list = chosen.goingBy(ConnectStep.OtherWays)
        val facts = SetupFacts(list.goingBy(ConnectStep.WebAddress), PhoneLink.SIGNED_OUT)
        assertEquals(listOf(SetupPage.QUESTION, SetupPage.CHOOSE_APP, SetupPage.SIGN_IN, SetupPage.OTHER_WAYS, SetupPage.OTHER_WAY), facts.stops.map { it.page })
        assertEquals(list, facts.goBack())
        assertEquals(SetupPage.TERMS, SetupFacts(list, PhoneLink.SIGNED_OUT, needsTerms = true).page)
        assertEquals(chosen, SetupFacts(list, PhoneLink.SIGNED_OUT, needsTerms = true).goBack())
    }

    @Test fun `back never leaves the same page on the screen`() {
        for (facts in listFacts().filterNot { it.needsTerms && it.attempt.choices.count { choice -> choice is SetupChoice.OtherWay } > 1 }) {
            val beneath = facts.stops.dropLast(1).lastOrNull() ?: continue
            val sameSteps = facts.attempt.choices.last().changesOnlyTheSteps && facts.page == SetupPage.CONNECT
            assertTrue(sameSteps || beneath.page != facts.page, "$facts")
        }
    }

    @Test fun `finish later is offered from signing in onwards`() {
        assertEquals(listOf(SetupPage.QUESTION, SetupPage.CHOOSE_APP, SetupPage.CONNECTED), SetupPage.entries.filterNot(SetupPage::canFinishLater))
    }

    @Test fun `nothing chosen earlier is shown again once the app is approved`() {
        for (facts in listFacts().filter { it.signIn != null }) {
            assertEquals(listOf(facts), facts.stops)
            assertNull(facts.goBack())
            assertEquals(false, facts.isAwaitingSignIn)
        }
    }

    @Test fun `a sign-in is waited for only on the pages that show how to connect`() {
        val awaiting = listFacts().filter { it.isAwaitingSignIn }.map { it.page }.toSet()
        assertEquals(setOf(SetupPage.CONNECT, SetupPage.OTHER_WAY), awaiting)
    }

    @Test fun `a phone is linked only once the terms are accepted and the account confirmed`() {
        fun decide(hasAcceptedTerms: Boolean = true, isConfirming: Boolean = false, hasAddress: Boolean = false, isSignInOffered: Boolean = false) =
            PhoneLink.decide(hasAcceptedTerms, isConfirming, hasAddress, isSignInOffered)
        assertEquals(PhoneLink.SIGNED_OUT, decide(hasAcceptedTerms = false, hasAddress = true))
        assertEquals(PhoneLink.WORKING, decide(isConfirming = true, hasAddress = true, isSignInOffered = true))
        assertEquals(PhoneLink.READY, decide(hasAddress = true, isSignInOffered = true))
        assertEquals(PhoneLink.SIGNED_OUT, decide(isSignInOffered = true))
        assertEquals(PhoneLink.WORKING, decide())
    }

    private fun listFacts(): List<SetupFacts> {
        val switches = listOf(false, true)
        return listAttempts().flatMap { attempt ->
            PhoneLink.entries.flatMap { link ->
                val linked = SetupFacts(attempt, link)
                switches.flatMap { listOf(linked.copy(needsTerms = it), linked.copy(needsTerms = it, isPaused = true)) }
                    .flatMap { facts -> switches.map { facts.copy(needsAccess = it) } }
                    .flatMap { facts -> switches.map { facts.copy(areNoticesUndecided = it) } }
                    .flatMap { facts -> listOf(facts) + SignInCollection.entries.map { facts.copy(signIn = SetupSignIn(signedIn, it)) } }
            }
        }
    }
}
