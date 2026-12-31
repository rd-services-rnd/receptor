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

class AnotherAppTest {
    private val question = FirstQuestion.RECENT_STEPS
    private val claude = connect("claude", "Claude", signedInAt = 10)
    private val chatGpt = connect("chatgpt", "ChatGPT", signedInAt = 30)
    private val first = SetupPlace().asking(question).choosing(ConnectClient.CLAUDE)
    private val another = SetupPlace().choosingApp(listOf(claude), nowMs = 20)
    private val waiting = SetupPlace(waitingQuestion = WaitingQuestion("claude", question))

    private fun connect(id: String, name: String, signedInAt: Long) =
        Connection(id, "", name, "", id, createdAt = signedInAt, lastUsedAt = signedInAt, signedInAt = signedInAt, path = SignInPath.ReceptorAddress)

    private fun toReady(vararg connections: Connection) = connections.map { checkNotNull(ConnectionRef.find(it.hostedRef())) }.toSet()

    @Test fun `another app starts at the same picker, without a question`() {
        assertEquals(SetupPage.CHOOSE_APP, SetupFacts(checkNotNull(another.attempt), PhoneLink.READY).page)
        assertNull(another.question)
        assertNull(SetupFacts(checkNotNull(another.attempt), PhoneLink.READY).goBack())
    }

    @Test fun `another app has the same pages as the first one from the picker on`() {
        val chosen = checkNotNull(another.choosing(ConnectClient.CHATGPT).attempt)
        val expected = mapOf(PhoneLink.SIGNED_OUT to SetupPage.SIGN_IN, PhoneLink.WORKING to SetupPage.LINK, PhoneLink.READY to SetupPage.CONNECT)
        for ((link, page) in expected) {
            assertEquals(page, SetupFacts(chosen, link).page)
            assertEquals(another.attempt, SetupFacts(chosen, link).goBack())
            assertEquals(true, SetupFacts(chosen, link).canFinishLater)
        }
    }

    @Test fun `the app that already works doesn't finish connecting the next one`() {
        val next = another.choosing(ConnectClient.CHATGPT)
        assertEquals(next.attempt, next.findShown(isSetUp = true, listOf(claude)))
        assertEquals(next, next.settling(listOf(claude), toReady(claude), nowMs = 40))
        assertEquals(next.attempt, next.findShown(isSetUp = true, listOf(claude, chatGpt)))
        assertNull(next.findShown(isSetUp = true, listOf(claude, chatGpt.copy(collectedAt = 35))))
        assertEquals(SetupPlace(), next.settling(listOf(claude, chatGpt), toReady(claude, chatGpt), nowMs = 40))
    }

    @Test fun `signing the same app in again counts only from when it was chosen`() {
        val again = another.choosing(ConnectClient.CLAUDE)
        assertEquals(again, again.settling(listOf(claude), toReady(claude), nowMs = 40))
        val renewed = claude.copy(signedInAt = 25)
        assertEquals(SetupPlace(), again.settling(listOf(renewed), toReady(renewed), nowMs = 40))
    }

    @Test fun `set-up is finished only when the AI app has its sign-in`() {
        for (place in listOf(first, another.choosing(ConnectClient.CHATGPT))) {
            for (ready in listOf<Set<ConnectionRef>?>(null, emptySet())) assertEquals(place, place.settling(listOf(chatGpt), ready, nowMs = 31), "$ready")
        }
    }

    @Test fun `the question waits for the app it was picked for, whatever connects later`() {
        val settled = first.settling(listOf(claude), toReady(claude), nowMs = 11)
        assertEquals(waiting, settled)
        val both = settled.choosingApp(listOf(claude), nowMs = 20).choosing(ConnectClient.CHATGPT).settling(listOf(claude, chatGpt), toReady(claude, chatGpt), nowMs = 40)
        assertEquals(waiting, both)
        assertEquals(waiting, both.settling(listOf(claude, chatGpt.copy(lastUsedAt = 50)), toReady(claude), nowMs = 60))
        assertEquals(SetupPlace(), both.settling(listOf(claude.copy(lastUsedAt = 50), chatGpt), toReady(claude), nowMs = 60))
    }

    @Test fun `a question whose app was disconnected is dropped`() {
        assertEquals(SetupPlace(), waiting.settling(listOf(chatGpt), toReady(chatGpt), nowMs = 40))
    }

    @Test fun `pressing Done forgets only that app's question`() {
        assertEquals(SetupPlace(), first.finishing(claude).forgettingQuestion("claude"))
        assertEquals(waiting, waiting.finishing(chatGpt).forgettingQuestion("chatgpt"))
    }

    @Test fun `an app connected another way doesn't end the one being connected`() {
        val next = another.choosing(ConnectClient.CHATGPT)
        assertEquals(next, next.finishing(claude.copy(id = "tailnet", signedInAt = 30, path = SignInPath.Tailnet("100.64.0.9"))))
    }

    @Test fun `Back out of another app leaves nothing to finish, and finish later does`() {
        val next = another.choosing(ConnectClient.CHATGPT)
        assertEquals(SetupPlace(), next.leaving(listOf(claude)))
        assertEquals(next.copy(isPutOff = true), next.puttingOff())
        assertEquals(next.copy(isPutOff = true), next.leaving(listOf(claude, chatGpt)))
        assertEquals(first.puttingOff(), first.leaving(emptyList()))
    }

    @Test fun `connecting an agent picks up an unfinished first set-up at the picker`() {
        val later = first.puttingOff().choosingApp(emptyList(), nowMs = 20)
        assertEquals(SetupPage.CHOOSE_APP, SetupFacts(checkNotNull(later.attempt), PhoneLink.READY).page)
        assertEquals(question, later.question)
    }

    @Test fun `connecting another app keeps the question of the one just connected`() {
        assertEquals(another.copy(waitingQuestion = waiting.waitingQuestion), first.choosingApp(listOf(claude), nowMs = 20))
    }

    @Test fun `reconnecting opens on that app's own steps and has nothing beneath it`() {
        for (client in ConnectClient.entries) {
            val name = client.registeredNames.firstOrNull() ?: "An unknown app"
            val attempt = checkNotNull(SetupPlace().reconnecting(claude.copy(clientName = name), listOf(claude), nowMs = 20).attempt)
            val facts = SetupFacts(attempt, PhoneLink.READY, areNoticesUndecided = true)
            assertEquals(client, attempt.client)
            assertEquals(SetupPage.CONNECT, facts.page)
            assertTrue(attempt.toConnectStep(client).isReconnect)
            assertNull(facts.goBack())
            assertEquals(false, facts.canFinishLater)
        }
    }

    @Test fun `only a reconnect knows which connection it is for`() {
        assertEquals(claude, SetupPlace().reconnecting(claude, listOf(claude), nowMs = 20).attempt?.findReconnected(listOf(chatGpt, claude)))
        assertNull(SetupPlace().reconnecting(claude, listOf(claude), nowMs = 20).attempt?.findReconnected(listOf(chatGpt)))
        assertNull(another.attempt?.findReconnected(listOf(claude)))
    }

    @Test fun `adding for the first time while reconnecting is undone by Back`() {
        val attempt = checkNotNull(SetupPlace().reconnecting(claude, listOf(claude), nowMs = 20).attempt)
        val step = attempt.toConnectStep(ConnectClient.CLAUDE)
        val firstTime = attempt.connecting(step.copy(isReconnect = false))
        assertEquals(step.copy(isReconnect = false), firstTime.toConnectStep(ConnectClient.CLAUDE))
        assertEquals(attempt, SetupFacts(firstTime, PhoneLink.READY).goBack())
        assertEquals(attempt, firstTime.connecting(step.copy(isReconnect = false, saysAdded = true)))
    }

    @Test fun `trying again after a sign-in was missed keeps the question and the computer`() {
        val onComputer = first.showing(checkNotNull(first.attempt).moving(toComputer = true))
        val again = onComputer.reconnecting(claude, listOf(claude), nowMs = 20)
        assertEquals(true, again.isOnComputer)
        assertEquals(waiting.waitingQuestion, again.waitingQuestion)
        assertEquals(waiting, again.settling(listOf(claude.copy(signedInAt = 25)), toReady(claude), nowMs = 40))
        val replaced = claude.copy(id = "claude-2", grant = "2", signedInAt = 25)
        assertEquals(WaitingQuestion("claude-2", question), again.settling(listOf(claude, replaced), toReady(replaced), nowMs = 40).waitingQuestion)
    }

    @Test fun `Home shows the unfinished app and the question that waits for another`() {
        fun list(place: SetupPlace, vararg connections: Connection, nowMs: Long = 31) =
            UnfinishedSetup.list(place, isSetUp = true, connections.toList(), toReady(claude), isLinkOnline = true, nowMs)
        val later = waiting.choosingApp(listOf(claude), nowMs = 20).choosing(ConnectClient.CHATGPT).puttingOff()
        assertEquals(listOf(UnfinishedSetup.Connect(ConnectClient.CHATGPT), UnfinishedSetup.Ask(question, claude)), list(later, claude))
        assertEquals(listOf(UnfinishedSetup.Connect(ConnectClient.CHATGPT), UnfinishedSetup.Ask(question, claude)), list(later, claude, chatGpt))
        assertEquals(listOf(UnfinishedSetup.TryAgain(chatGpt), UnfinishedSetup.Ask(question, claude)), list(later, claude, chatGpt, nowMs = 30 + SignInCollection.LIMIT_MS))
        assertEquals(emptyList(), list(SetupPlace(), claude, chatGpt))
    }
}
