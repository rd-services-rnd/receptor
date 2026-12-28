package receptor.core.connection

import receptor.core.gateway.GatewayAccount
import receptor.core.remote.P256TestSigner
import receptor.core.remote.RelayNarrowKey
import receptor.core.remote.RelayNarrowTestVector
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RelayChoiceTest {
    private val key = RelayNarrowTestVector.PUBLIC_KEY
    private val other = P256TestSigner.toBuiltInText(P256TestSigner.newKeyPair())
    private fun origin(host: String) = requireNotNull(PublicOrigin.findDirect("https://$host") { error(it) })

    @Test fun receptorKeepsItsEndpointsAndExistingReplayCounter() {
        val relay = RelayChoice.parseStored(null, key) { error(it) }
        assertEquals("https://mcp.receptor.sh", relay.gateway)
        assertEquals("api.receptorrelay.com", relay.controlHost)
        assertEquals("remote_seq", relay.sequenceKey.value)
        assertIs<RelayNarrowKey.BuiltIn>(relay.signingKey)
        assertEquals(RelayNarrowKey.NotBuiltIn, RelayChoice.parseStored(null, "") { error(it) }.signingKey)
    }

    @Test fun onlyAChosenServerHasAnOwnServerHost() {
        assertEquals(null, RelayChoice.parseStored(null, key) { error(it) }.findOwnServerHost())
        assertEquals("one.example", RelayChoice.parseStored("https://one.example\n$key", other) { error(it) }.findOwnServerHost())
    }

    @Test fun onlyAServerThatNamesAnotherAccountHasSeparateAccounts() {
        val receptor = RelayChoice.parseStored(null, key) { error(it) }
        val own = RelayChoice.parseStored("https://one.example\n$key", other) { error(it) }
        assertTrue(receptor.hasSeparateAccounts(null))
        assertFalse(own.hasSeparateAccounts(null))
        assertFalse(own.hasSeparateAccounts(GatewayAccount.parse("owner@one.example")))
        assertTrue(own.hasSeparateAccounts(GatewayAccount.parse("sam@team.example")))
    }

    @Test fun aKeyKeepsItsCounterAcrossHostsAndAnotherKeyStartsSeparately() {
        val first = RelayChoice.parseStored("https://one.example\n$key", other) { error(it) }
        assertEquals("https://one.example", first.gateway)
        assertEquals("one.example", first.controlHost)
        assertEquals("remote_seq_f06b0fb501779051709f860fec76e674671c22cacb3579a122f1d405d17adec2", first.sequenceKey.value)
        assertEquals(first.sequenceKey, RelayChoice.parseIndependent(origin("two.example"), key, "").sequenceKey)
        assertNotEquals(first.sequenceKey, RelayChoice.parseIndependent(origin("one.example"), other, "").sequenceKey)
    }

    @Test fun anUnreadableSelectionCannotVerifyWithTheBundledKey() {
        val events = mutableListOf<String>()
        for (stored in listOf("", "https://one.example", "https://one.example\nbad", "https://one.example\n$key")) {
            assertEquals(RelayNarrowKey.Unreadable, RelayChoice.parseStored(stored, key, events::add).signingKey)
        }
        assertEquals(4, events.size)
    }

    @Test fun anIndependentServerCannotClaimEitherReceptorHostOrResetItsCounter() {
        for (host in listOf("mcp.receptor.sh", "api.receptorrelay.com")) {
            assertFailsWith<IllegalArgumentException> { RelayChoice.parseIndependent(origin(host), key, other) }
        }
        for (invalid in listOf("", "invalid", other)) {
            assertFailsWith<IllegalArgumentException> { RelayChoice.parseIndependent(origin("one.example"), invalid, other) }
        }
    }
}
