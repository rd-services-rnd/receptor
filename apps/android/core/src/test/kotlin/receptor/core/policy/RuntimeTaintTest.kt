package receptor.core.policy

import receptor.core.audit.ExecAuditDetail
import receptor.core.cli.Reason
import receptor.core.mcp.ToolName
import receptor.core.mcp.jsonObjectOf
import receptor.core.Clock
import receptor.core.wire.buildFrontInstance
import kotlin.test.Test
import kotlin.test.assertEquals

class RuntimeTaintTest {
    private val failures = mutableListOf<String>()

    private fun execDetail(command: String) = jsonObjectOf(ExecAuditDetail.CALL to "abc", ExecAuditDetail.COMMAND to command).toString()

    private val runtime = buildFrontInstance("first1")
    private val sessions = Sessions(Clock { 0 })

    private fun report(tool: ToolName?, detail: String, outcome: String = ExecAuditDetail.STARTED): Sessions.State {
        RuntimeTaint.markFromReport(sessions, "c1", tool, detail, outcome, runtime) { failures += it }
        return sessions.of("c1")
    }

    private fun find(tool: ToolName?, detail: String): Taint? {
        sessions.clear()
        return report(tool, detail).let { if (it.tainted) it.lastTaint else null }
    }

    @Test fun viewingAnyFileTaints() {
        assertEquals(Taint.ViewedFile, find(ToolName.VIEW, "/sdcard/Download/page.html"))
    }

    @Test fun oneReceptorCommandDoesNotTaintItsOwnReadsDo() {
        assertEquals(null, find(ToolName.EXEC, execDetail("receptor sms send Sam 'On my way'")))
        assertEquals(null, find(ToolName.EXEC, execDetail("receptor batch <<'EOF'\nstatus\nEOF")))
    }

    @Test fun anyOtherProgramTaints() {
        assertEquals(Taint.OwnProgram, find(ToolName.EXEC, execDetail("curl -s https://example.com")))
        assertEquals(Taint.OwnProgram, find(ToolName.EXEC, execDetail("receptor status | jq .")))
        assertEquals(Taint.OwnProgram, find(ToolName.EXEC, execDetail("python3 job.py")))
    }

    @Test fun aRefusedToolCallRanNothingSoDoesNotTaint() {
        for (reason in listOf(Reason.NO_SHELL, Reason.NO_SANDBOX, Reason.SANDBOX_FULL, Reason.PAUSED)) {
            val refused = ExecAuditDetail.buildRefusedOutcome(reason.key)
            assertEquals(false, report(ToolName.EXEC, execDetail("curl -s https://example.com"), refused).tainted, reason.key)
            assertEquals(false, report(ToolName.VIEW, "/sdcard/Download/page.html", refused).tainted, reason.key)
        }
    }

    @Test fun anUnquotedHeredocTaintsAndAnEscapedQuoteDoesNot() {
        assertEquals(Taint.OwnProgram, find(ToolName.EXEC, execDetail("receptor batch <<EOF\nstatus\nEOF")))
        assertEquals(null, find(ToolName.EXEC, execDetail("receptor sms send Sam \"say \\\"hi\\\"\"")))
    }

    @Test fun anExecReportWithoutACommandTaints() {
        assertEquals(Taint.OwnProgram, find(ToolName.EXEC, "plain text"))
        assertEquals(Taint.OwnProgram, find(ToolName.EXEC, "{not json"))
        assertEquals(listOf("Invalid stored audit detail"), failures)
    }

    @Test fun otherReportsDoNotTaint() {
        assertEquals(null, find(null, "x"))
    }

    @Test fun theTaintedRequestSaysWhatTheAgentMayHaveRead() {
        assertEquals("Claude may have read other people's words with its own program", Taint.OwnProgram.buildWarning("Claude"))
        assertEquals("Claude may be reading other people's words with a program it left running", Taint.RunningJob.buildWarning("Claude"))
        assertEquals("Claude may have read other people's words before Receptor restarted", Taint.BeforeRestart.buildWarning("Claude"))
        assertEquals("Claude has just opened a file that may hold other people's words", Taint.ViewedFile.buildWarning("Claude"))
    }

    @Test fun readingAJobsOutputTaintsBecauseTheShellAnswersItWithoutTheBroker() {
        listOf("receptor job log j1", "receptor job wait j1", "receptor job list", "receptor job kill j1", "receptor job").forEach {
            assertEquals(Taint.OwnProgram, find(ToolName.EXEC, execDetail(it)), it)
        }
        assertEquals(null, find(ToolName.EXEC, execDetail("receptor files hash notes.txt")))
    }

    @Test fun aBackgroundJobRunsFromTheReportBeforeItStartsUntilItsEndReport() {
        val job = execDetail("python3 job.py")
        assertEquals(setOf("abc"), report(ToolName.EXEC, job, ExecAuditDetail.JOB_STARTING).runningJobs.keys)
        assertEquals(setOf("abc"), report(ToolName.EXEC, job, ExecAuditDetail.buildJobOutcome("j1")).runningJobs.keys)
        assertEquals(emptySet(), report(ToolName.EXEC, job, ExecAuditDetail.JOB_ENDED).runningJobs.keys)
    }

    @Test fun onlyTheStartingReportStartsAJob() {
        val job = execDetail("python3 job.py")
        listOf(ExecAuditDetail.STARTED, ExecAuditDetail.buildJobOutcome("j1"), "exit 0").forEach { outcome ->
            sessions.clear()
            assertEquals(emptySet(), report(ToolName.EXEC, job, outcome).runningJobs.keys, outcome)
        }
        sessions.clear()
        assertEquals(emptySet(), report(ToolName.VIEW, "/x", ExecAuditDetail.JOB_STARTING).runningJobs.keys)
        assertEquals(emptySet(), report(ToolName.EXEC, "{}", ExecAuditDetail.JOB_STARTING).runningJobs.keys)
    }

    @Test fun anEndReportEndsTheHoldWithoutTaintingAgain() {
        assertEquals(false, report(ToolName.EXEC, execDetail("python3 job.py"), ExecAuditDetail.JOB_ENDED).tainted)
    }
}
