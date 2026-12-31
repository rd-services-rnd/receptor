package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.auth.SignInPath
import receptor.core.auth.hostedRef
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import receptor.core.connect.SignInCollection
import receptor.core.remote.ConnectionRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnfinishedSetupTest {
    private val question = FirstQuestion.RECENT_PETS
    private val fresh = Connection("a", "", "Claude", "", "", createdAt = 10, lastUsedAt = 10)
    private val used = fresh.copy(lastUsedAt = 20)
    private val hosted = fresh.copy(path = SignInPath.ReceptorAddress)

    private fun find(question: FirstQuestion?, client: ConnectClient?, connections: List<Connection>, ready: Set<ConnectionRef>? = null, nowMs: Long = 11, isLinkOnline: Boolean = true) =
        UnfinishedSetup.list(toPlace(question, client), isSetUp = true, connections, ready, isLinkOnline, nowMs).also { assertTrue(it.size <= 1, "$it") }.singleOrNull()

    private fun toPlace(question: FirstQuestion?, client: ConnectClient?): SetupPlace {
        val asked = question?.let(SetupPlace()::asking) ?: SetupPlace()
        return client?.let { asked.choosing(it) } ?: asked
    }

    @Test fun `a request from the chosen app takes the place of the card to continue`() {
        val place = toPlace(question, ConnectClient.CLAUDE)
        val unfinished = listOf(UnfinishedSetup.Connect(ConnectClient.CLAUDE), UnfinishedSetup.Ask(question, used))
        assertEquals(unfinished.drop(1), UnfinishedSetup.listBesideRequest(unfinished, place, askedBy = "Claude"))
        for (askedBy in listOf("ChatGPT", null)) assertEquals(unfinished, UnfinishedSetup.listBesideRequest(unfinished, place, askedBy))
        assertEquals(unfinished, UnfinishedSetup.listBesideRequest(unfinished, SetupPlace(), askedBy = "Claude"))
    }

    @Test fun `someone who left before connecting goes back to the app they chose`() {
        assertEquals(UnfinishedSetup.Connect(ConnectClient.CHATGPT), find(question, ConnectClient.CHATGPT, emptyList()))
        assertEquals(UnfinishedSetup.Connect(null), find(question, null, emptyList()))
        assertEquals(UnfinishedSetup.Connect(ConnectClient.CLAUDE), find(null, ConnectClient.CLAUDE, emptyList()))
    }

    @Test fun `someone who never chose anything is asked to finish only until they are set up`() {
        assertEquals(listOf(UnfinishedSetup.Connect(null)), UnfinishedSetup.list(SetupPlace(), isSetUp = false, emptyList(), ready = null, isLinkOnline = true, nowMs = 11))
        assertEquals(emptyList(), UnfinishedSetup.list(SetupPlace(), isSetUp = true, emptyList(), ready = null, isLinkOnline = true, nowMs = 11))
        assertEquals(emptyList(), UnfinishedSetup.list(SetupPlace(), isSetUp = false, listOf(fresh), ready = null, isLinkOnline = true, nowMs = 11))
    }

    @Test fun `a connected app that hasn't been asked still has the question waiting`() {
        val waiting = find(question, ConnectClient.CHATGPT, listOf(fresh))
        assertEquals(UnfinishedSetup.Ask(question, fresh), waiting)
        assertEquals(ConnectClient.CLAUDE, (waiting as UnfinishedSetup.Ask).client)
    }

    @Test fun `nothing is left to do once the app has used the phone or no question was picked`() {
        assertNull(find(question, ConnectClient.CLAUDE, listOf(used)))
        assertNull(find(null, ConnectClient.CLAUDE, listOf(fresh)))
        assertNull(find(null, null, emptyList()))
    }

    @Test fun `the question waits for the app that connected last`() {
        val again = fresh.copy(id = "b", createdAt = 12, lastUsedAt = 12)
        assertEquals(UnfinishedSetup.Ask(question, again), find(question, ConnectClient.CLAUDE, listOf(again, fresh)))
    }

    @Test fun `an app that hasn't collected its sign-in finishes first, then tries again`() {
        assertEquals(UnfinishedSetup.Connect(ConnectClient.CLAUDE), find(question, ConnectClient.CLAUDE, listOf(hosted), emptySet()))
        assertEquals(UnfinishedSetup.Connect(ConnectClient.CLAUDE), find(question, client = null, listOf(hosted), emptySet()))
        assertEquals(UnfinishedSetup.TryAgain(hosted), find(question, ConnectClient.CLAUDE, listOf(hosted), emptySet(), nowMs = 10 + SignInCollection.LIMIT_MS))
        assertEquals(UnfinishedSetup.Ask(question, hosted), find(question, ConnectClient.CLAUDE, listOf(hosted), ready = null))
        assertEquals(UnfinishedSetup.Ask(question, hosted), find(question, ConnectClient.CLAUDE, listOf(hosted), setOf(checkNotNull(ConnectionRef.find(hosted.hostedRef())))))
    }

    @Test fun `Home still says to finish while the page does, when a sign-in can't be reported because the phone is offline`() {
        for (asked in listOf(question, null)) {
            assertEquals(UnfinishedSetup.Connect(ConnectClient.CLAUDE), find(asked, ConnectClient.CLAUDE, listOf(hosted), ready = null, isLinkOnline = false))
            val signIn = SetupSignIn.find(checkNotNull(toPlace(asked, ConnectClient.CLAUDE).attempt), listOf(hosted), ready = null, isLinkOnline = false, nowMs = 11)
            assertEquals(SignInCollection.WAITING, signIn?.collection)
        }
    }

    @Test fun `an app that isn't being set up keeps its question while the phone is offline`() {
        val place = SetupPlace(waitingQuestion = WaitingQuestion(hosted.id, question))
        assertEquals(listOf(UnfinishedSetup.Ask(question, hosted)), UnfinishedSetup.list(place, isSetUp = true, listOf(hosted), ready = null, isLinkOnline = false, nowMs = 11))
    }
}
