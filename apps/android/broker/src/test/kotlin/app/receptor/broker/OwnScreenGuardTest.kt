package app.receptor.broker

import app.receptor.broker.risk.OwnScreenGuard
import app.receptor.broker.risk.Risks
import app.receptor.broker.screen.ScreenWaitFor
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnScreenGuardTest {
    @Test fun `Receptor's screens are refused while neither own-screen switch is on for the calling agent`() {
        val failure = assertFailsWith<CommandFailure> { OwnScreenGuard.requireOpen(isApprovalShowing = true, "Sam") { false } }
        assertEquals(Reason.HIDDEN, failure.refusal)
        assertEquals("Receptor's own screen is showing; it can't be read or touched.", failure.message)
        assertEquals("Wait until Sam has left Receptor, then try again.", failure.hint)
    }

    @Test fun `answering its own requests opens only the request screen`() {
        assertEquals(Risks.Switch.SELF_APPROVE,
            OwnScreenGuard.requireOpen(isApprovalShowing = true, "Sam") { it == Risks.Switch.SELF_APPROVE })
        assertFailsWith<CommandFailure> {
            OwnScreenGuard.requireOpen(isApprovalShowing = false, "Sam") { it == Risks.Switch.SELF_APPROVE }
        }
    }

    @Test fun `the guard names the switch that admitted the screen`() {
        assertEquals(Risks.Switch.SELF_SCREENS,
            OwnScreenGuard.requireOpen(isApprovalShowing = false, "Sam") { it == Risks.Switch.SELF_SCREENS })
        assertEquals(Risks.Switch.SELF_SCREENS,
            OwnScreenGuard.requireOpen(isApprovalShowing = true, "Sam") { it == Risks.Switch.SELF_SCREENS })
        assertEquals(Risks.Switch.SELF_APPROVE,
            OwnScreenGuard.requireOpen(isApprovalShowing = true, "Sam") { true })
    }

    private val waitFor = ScreenWaitFor(BrokerApp())

    private fun buildCall() = Call(waitFor, Args.parse(listOf("Send"), waitFor.allOptions()), Caller("c1", "Claude", "grant"), PathIo(emptyMap()), listOf("Send")) {}

    @Test fun anApprovedModulesScreenCountsAsReceptorsOwn() {
        val approved = setOf("example.module")

        assertTrue(OwnScreenGuard.isOwnScreen("example.module") { it in approved })
        assertTrue(OwnScreenGuard.isOwnScreen(Wire.BROKER_PACKAGE) { false })
        assertFalse(OwnScreenGuard.isOwnScreen("com.example.mail") { it in approved })
    }

    private fun admit(call: Call, use: OwnScreenGuard.Use, uses: MutableList<String>) =
        OwnScreenGuard.admit(call, use, isApprovalShowing = false, "Sam", { it == Risks.Switch.SELF_SCREENS }) { s, detail -> uses += "${s.id}: $detail" }

    @Test fun `a command that polls Receptor's screen records each switch and use once`() {
        val uses = mutableListOf<String>()
        val call = buildCall()
        repeat(50) { admit(call, OwnScreenGuard.Use.READ, uses) }
        admit(call, OwnScreenGuard.Use.ACT, uses)
        admit(call, OwnScreenGuard.Use.ACT, uses)
        assertEquals(listOf("${Risks.Switch.SELF_SCREENS.id}: read Receptor's screen", "${Risks.Switch.SELF_SCREENS.id}: acted in Receptor"), uses)
    }

    @Test fun `each command records its own use`() {
        val uses = mutableListOf<String>()
        admit(buildCall(), OwnScreenGuard.Use.READ, uses)
        admit(buildCall(), OwnScreenGuard.Use.READ, uses)
        assertEquals(2, uses.size)
    }

    @Test fun `a refused look records nothing`() {
        val uses = mutableListOf<String>()
        assertFailsWith<CommandFailure> {
            OwnScreenGuard.admit(buildCall(), OwnScreenGuard.Use.READ, isApprovalShowing = false, "Sam", { false }) { s, _ -> uses += s.id }
        }
        assertEquals(emptyList(), uses)
    }
}
