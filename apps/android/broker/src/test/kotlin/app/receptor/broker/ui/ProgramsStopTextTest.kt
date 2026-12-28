package app.receptor.broker.ui

import app.receptor.broker.StringsXml
import receptor.core.policy.CodeAccess
import receptor.core.sandbox.SandboxPlan
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals

class ProgramsStopTextTest {
    private fun text(ask: ProgramsStopAsk) = buildProgramsStopText(ask) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    private fun oneAgent(sandbox: SandboxPlan) = ProgramsStopAsk.OneAgent("Claude", sandbox) {}

    @Test fun goingOfflineSaysTheAgentsFilesMoveWithIt() {
        assertEquals(
            "This stops Claude's running programs. Its files are kept.",
            text(oneAgent(SandboxPlan.Reuse(SandboxSlot.OFFLINE1, filesFrom = SandboxSlot.ONLINE1))),
        )
        assertEquals(
            "This stops Claude's running programs. Its files are kept.",
            text(oneAgent(SandboxPlan.Reuse(SandboxSlot.ONLINE1, filesFrom = SandboxSlot.OFFLINE1))),
        )
    }

    @Test fun aChangeThatMovesNoFilesOnlySaysProgramsStop() {
        assertEquals("This stops Claude's running programs.", text(oneAgent(SandboxPlan.NotNeeded)))
        assertEquals("This stops Claude's running programs.", text(oneAgent(SandboxPlan.Reuse(SandboxSlot.OFFLINE1, filesFrom = null))))
        assertEquals("This stops Claude's running programs.", text(oneAgent(SandboxPlan.Refuse(CodeAccess.OFFLINE))))
    }

    @Test fun movingEveryAgentDownKeepsItsOwnWarning() {
        assertEquals(
            "Agents moved to Careful stop their running programs. Their files are kept.",
            text(ProgramsStopAsk.EveryAgent {}),
        )
    }

    @Test fun movingOneAgentDownSaysItsFilesAreKept() {
        assertEquals(
            "This stops Claude's running programs. Its files are kept.",
            text(ProgramsStopAsk.OneAgentKeepingFiles("Claude") {}),
        )
    }
}
