package receptor.core.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SignInTargetsTest {
    private fun connection(id: String, clientName: String, createdAt: Long = 0L, signedInAt: Long? = null, lastUsedAt: Long = 0L) =
        Connection(id, "rc_$id", clientName, "http://localhost/cb", "rg_$id", createdAt, lastUsedAt, signedInAt, name = clientName)

    @Test fun aKnownAppMatchesEveryNameThatMeansTheSameApp() {
        val connections = listOf(
            connection("code", "Claude Code"),
            connection("phone", "Claude Code (phone)"),
            connection("web", "Claude"),
            connection("gpt", "ChatGPT"),
        )

        val ids = SignInTargets.list("claude code", connections) { false }.map { it.id }

        assertEquals(setOf("code", "phone"), ids.toSet())
    }

    @Test fun anotherClientMatchesOnlyTheSameNameIgnoringCase() {
        val connections = listOf(
            connection("same", "Goose"),
            connection("case", "GOOSE"),
            connection("longer", "Goose Desktop"),
            connection("known", "Claude"),
        )

        val ids = SignInTargets.list("goose", connections) { false }.map { it.id }

        assertEquals(setOf("same", "case"), ids.toSet())
    }

    @Test fun signedInAgentsAreNeverOffered() {
        val connections = listOf(connection("in", "Claude Code"), connection("out", "Claude Code"))

        val ids = SignInTargets.list("Claude Code", connections) { it == "in" }.map { it.id }

        assertEquals(listOf("out"), ids)
    }

    @Test fun theMostRecentSignInComesFirstThenTheMostRecentUse() {
        val connections = listOf(
            connection("old", "Claude Code", createdAt = 100L, signedInAt = 200L, lastUsedAt = 900L),
            connection("unfinished", "Claude Code", createdAt = 500L),
            connection("recent", "Claude Code", createdAt = 100L, signedInAt = 700L, lastUsedAt = 700L),
            connection("recentUsedLater", "Claude Code", createdAt = 100L, signedInAt = 700L, lastUsedAt = 800L),
        )

        val ids = SignInTargets.list("Claude Code", connections) { false }.map { it.id }

        assertEquals(listOf("recentUsedLater", "recent", "unfinished", "old"), ids)
    }

    @Test fun theLastSignInIsWhenTheSignInFinishedOrElseWhenItWasApproved() {
        assertEquals(700L, SignInTargets.toLastSignInMs(connection("a", "Claude Code", createdAt = 100L, signedInAt = 700L)))
        assertEquals(100L, SignInTargets.toLastSignInMs(connection("b", "Claude Code", createdAt = 100L)))
    }

    @Test fun aConnectionIsReplaceableOnlyWhenSignedOutAndOfTheSameApp() {
        val agent = connection("a", "Claude Code")

        assertTrue(SignInTargets.isReplaceable("Claude Code", agent) { false })
        assertFalse(SignInTargets.isReplaceable("Claude Code", agent) { true })
        assertFalse(SignInTargets.isReplaceable("Claude", agent) { false })
    }
}
