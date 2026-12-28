package app.receptor.broker

import app.receptor.broker.activity.PlainExec
import app.receptor.broker.activity.ActivityFeed.Kind
import kotlin.test.Test
import kotlin.test.assertEquals

class PlainExecTest {
    @Test fun `one receptor command reads as a command, and anything else as code`() {
        listOf("receptor status", "receptor sms send --to Bob 'see you at 6'", "receptor batch <<'EOF'\nstatus\nEOF").forEach {
            assertEquals(PlainExec.RECEPTOR_COMMAND, PlainExec.toPlainExec(it), it)
        }
        listOf("ls -la", "receptor status | jq .", "receptor job list", "python3 job.py", "").forEach {
            assertEquals(PlainExec.OWN_PROGRAM, PlainExec.toPlainExec(it), it)
        }
    }

    @Test fun `a command reads as a command and code reads as code, alone or in a group`() {
        assertEquals("Ran a command", StringsXml.getText(PlainExec.RECEPTOR_COMMAND.ranOnce))
        assertEquals("Ran 3 commands", StringsXml.getText(PlainExec.RECEPTOR_COMMAND.ranMany).format("3"))
        assertEquals("Ran code", StringsXml.getText(PlainExec.OWN_PROGRAM.ranOnce))
        assertEquals("Ran code 3 times", StringsXml.getText(PlainExec.OWN_PROGRAM.ranMany).format("3"))
    }

    @Test fun `only code shows as the agent's own program`() {
        assertEquals(Kind.SHELL, PlainExec.OWN_PROGRAM.kind)
        assertEquals(Kind.COMMAND, PlainExec.RECEPTOR_COMMAND.kind)
        PlainExec.entries.forEach { assertEquals(it, PlainExec.getByKind(it.kind)) }
    }
}
