package receptor.core.setup

import receptor.core.auth.Connection
import receptor.core.connect.ConnectClient
import receptor.core.connect.FirstQuestion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnfinishedSetupTest {
    private val question = FirstQuestion.RECENT_PETS
    private val fresh = Connection("a", "", "Claude", "", "", createdAt = 10, lastUsedAt = 10)
    private val used = fresh.copy(lastUsedAt = 20)

    @Test fun `someone who left before connecting goes back to the app they chose`() {
        assertEquals(UnfinishedSetup.Connect(ConnectClient.CHATGPT), UnfinishedSetup.find(question, ConnectClient.CHATGPT, emptyList()))
        assertEquals(UnfinishedSetup.Connect(null), UnfinishedSetup.find(question, null, emptyList()))
        assertEquals(UnfinishedSetup.Connect(ConnectClient.CLAUDE), UnfinishedSetup.find(null, ConnectClient.CLAUDE, emptyList()))
    }

    @Test fun `a connected app that hasn't been asked still has the question waiting`() {
        val waiting = UnfinishedSetup.find(question, ConnectClient.CHATGPT, listOf(fresh))
        assertEquals(UnfinishedSetup.Ask(question, fresh), waiting)
        assertEquals(ConnectClient.CLAUDE, (waiting as UnfinishedSetup.Ask).client)
    }

    @Test fun `nothing is left to do once an app has used the phone or no question was picked`() {
        assertNull(UnfinishedSetup.find(question, ConnectClient.CLAUDE, listOf(used)))
        assertNull(UnfinishedSetup.find(null, ConnectClient.CLAUDE, listOf(fresh)))
        assertNull(UnfinishedSetup.find(null, null, emptyList()))
        assertNull(UnfinishedSetup.find(question, ConnectClient.CLAUDE, listOf(fresh, fresh.copy(id = "b"))))
    }

    @Test fun `the question is answered by the first use, not by connecting`() {
        assertFalse(UnfinishedSetup.isAnswered(emptyList()))
        assertFalse(UnfinishedSetup.isAnswered(listOf(fresh)))
        assertTrue(UnfinishedSetup.isAnswered(listOf(fresh, used)))
    }
}
