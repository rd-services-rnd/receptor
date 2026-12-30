package app.receptor.broker.approval

import app.receptor.broker.ApprovalsFixture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import receptor.core.abilities.AbilityId
import receptor.core.auth.SignInTarget
import receptor.core.auth.hostedRef
import receptor.core.policy.AgentMode

class SignInRetryTest : ApprovalsFixture() {
    @Test fun `trying again after a sign-in nobody collected asks for the same choices and saves the answer on the same agent`() = runBlocking {
        val kept = keptAgent("old", "Claude", AgentMode.READ_ONLY)
        replaceable = listOf(kept)
        retry = SignInRetry(kept, AgentMode.READ_ONLY, excluded = setOf(AbilityId.HEALTH), offer = SignInOffer(AbilityId.HEALTH))

        val request = answerSignIn("s-retry", SignInTarget.Replace("old"), mode = AgentMode.CAREFUL, reconnect = kept.connection)

        assertEquals("Connect Claude to this phone?", request?.title)
        assertEquals(false, request?.isReconnect)
        assertEquals("SIGN_IN Claude\nhealth \n${kept.connection.hostedRef()}", request?.signedText())
        assertEquals(listOf<SignInTarget>(SignInTarget.Replace("old")), decidedTargets)
        assertEquals(listOf("create:careful+health"), events.filter { it.startsWith("create:careful+") })
        assertEquals(listOf("turn-on:c1:health"), events.filter { it.startsWith("turn-on") })
    }

    @Test fun `a retry the owner didn't approve changes nothing`() = runBlocking {
        val kept = keptAgent("old", "Claude", AgentMode.READ_ONLY)
        replaceable = listOf(kept)
        retry = SignInRetry(kept, AgentMode.READ_ONLY)
        isSignatureValid = false

        answerSignIn("s-retry", SignInTarget.Replace("old"), reconnect = kept.connection)

        assertNull(createdConnection)
        assertEquals(emptyList(), setUpEvents)
    }
}
