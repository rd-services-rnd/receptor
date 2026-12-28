package app.receptor.broker

import app.receptor.broker.commands.verbFor
import app.receptor.broker.pin.ScreenUnlock
import receptor.core.audit.CommandAuditText
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.screen.UnlockResult
import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenUnlockTest {
    private val command = ScreenUnlock(BrokerApp())

    private fun call(result: UnlockResult?) =
        Call(command, Args.parse(emptyList(), command.allOptions()), Caller("c1", "Claude", "grant"), PathIo(emptyMap()), emptyList()) {}
            .also { call -> result?.let { call.extra[ScreenUnlock.RESULT] = it.name } }

    private fun recordedDone(result: UnlockResult?) =
        CommandAuditText.build(command.describe(call(result)).done, isFailure = false) { verbFor(command.name, command.describe(call(result))) }.done

    @Test fun `a screen unlock records what it did, which Activity shows in place of Ran a command`() {
        assertEquals("Unlocked the phone with your PIN", recordedDone(UnlockResult.TYPED_PIN))
        assertEquals("Asked you to unlock the phone", recordedDone(UnlockResult.OWNER_UNLOCKED))
        assertEquals("Found the phone unlocked", recordedDone(UnlockResult.ALREADY_UNLOCKED))
    }

    @Test fun `a screen unlock that failed is named by what it tried`() {
        val failed = CommandAuditText.build(command.describe(call(null)).done, isFailure = true) { verbFor(command.name, command.describe(call(null))) }
        assertEquals("unlock the phone", failed.verb)
    }
}
