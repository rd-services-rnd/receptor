package app.receptor.broker

import app.receptor.broker.commands.Status
import app.receptor.broker.pin.UnlockWay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import receptor.core.Exit
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.FakeIo
import receptor.core.features.Features
import receptor.core.modules.pin.LockScreenPin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UnlockWayTest {
    private fun find(
        hasCommand: Boolean = true, canAct: Boolean = true, isPinUnlockOn: Boolean = true, canUsePinUnlock: Boolean = false, asksOwner: Boolean = true,
    ) = UnlockWay.of(hasCommand, canAct, isPinUnlockOn, canUsePinUnlock, asksOwner)

    @Test fun `an agent whose mode leaves unlocking out is never sent to the command`() {
        val way = find()
        assertEquals(UnlockWay.NOT_IN_MODE, way)
        assertEquals("not allowed in your mode. Ask Sam to unlock the phone", way.toStatusLine("Sam"))
        assertFalse("screen unlock" in way.toLockedFailure("Sam").hint.orEmpty())
    }

    @Test fun `a read-only agent can't unlock even where the owner would be asked`() {
        assertEquals(UnlockWay.NOT_IN_MODE, find(canAct = false, isPinUnlockOn = false))
    }

    @Test fun `an allowed agent is sent to the command`() {
        val way = find(canUsePinUnlock = true)
        assertEquals(UnlockWay.WITHOUT_OWNER, way)
        assertEquals("Run `receptor screen unlock` first.", way.toLockedFailure("Sam").hint)
    }

    @Test fun `with the switch off the owner is asked if they allow it`() {
        assertEquals(UnlockWay.ASKS_OWNER, find(isPinUnlockOn = false))
        assertEquals(UnlockWay.OWNER_ONLY, find(isPinUnlockOn = false, asksOwner = false))
    }

    @Test fun `a switch without a saved PIN does not promise an automatic unlock`() {
        fun way(pin: LockScreenPin, allowed: Boolean, asks: Boolean = true) =
            UnlockWay.of(true, true, true, allowed, asks, pin)

        assertEquals(UnlockWay.ASKS_OWNER, way(LockScreenPin.MISSING, true))
        assertEquals(UnlockWay.ASKS_OWNER, way(LockScreenPin.MISSING, false))
        assertEquals(UnlockWay.OWNER_ONLY, way(LockScreenPin.MISSING, true, asks = false))
        assertEquals(UnlockWay.OWNER_ONLY, way(LockScreenPin.UNKNOWN, true))
        assertEquals(UnlockWay.OWNER_ONLY, way(LockScreenPin.NO_PROVIDER, true))
        assertEquals(UnlockWay.WITHOUT_OWNER, way(LockScreenPin.SAVED, true))
    }

    @Test fun `without the command the owner is the only way`() {
        assertEquals(UnlockWay.OWNER_ONLY, find(hasCommand = false, canUsePinUnlock = true))
    }

    @Test fun `status names what the agent's mode leaves out, and says nothing when nothing is left out`() = runBlocking {
        val line = UnlockWay.NOT_IN_MODE.toStatusLine("Sam")
        val limited = readStatus(line, listOf("Read one-time codes", "Fill password fields"))
        assertTrue("screen_unlock: $line" in limited, limited.toString())
        assertTrue("not_allowed: Read one-time codes; Fill password fields" in limited, limited.toString())
        assertTrue(readStatus(null, emptyList()).none { it.startsWith("screen_unlock:") || it.startsWith("not_allowed:") })
    }

    private suspend fun readStatus(screenUnlock: String?, offAbilities: List<String>): List<String> {
        val commands = CommandRegistry({}, { null }).apply {
            add(Status(
                findAgent = { null },
                isAgentPaused = { false },
                readPhone = { Status.Phone(false, "Sam", Features.BASE, emptyMap(), false, null, screenUnlock, offAbilities, "none") },
                readLabel = { it },
                readHealth = { JsonObject(emptyMap()) },
            ))
        }
        val io = FakeIo()
        assertEquals(Exit.OK, commands.dispatch(listOf("status"), Caller("a", "Agent", "grant"), io))
        return io.out.lines()
    }
}
