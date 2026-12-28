package app.receptor.broker.ui

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.ModeMoveUp
import kotlin.test.Test
import kotlin.test.assertEquals

class AgentSheetTextTest {
    private fun text(id: Int, vararg args: Any) = String.format(StringsXml.getText(id), *args)

    @Test fun theAgentPageLineNamesTheClientAndWhenItWasConnectedAndUsed() {
        assertEquals("claude.ai · connected 12 Nov · used 1 min ago", text(R.string.connections_line_used, "claude.ai", "12 Nov", "1 min ago"))
        assertEquals("claude.ai · connected 12 Nov · not used yet", text(R.string.connections_line_not_used, "claude.ai", "12 Nov"))
    }

    @Test fun theMoveUpSheetSaysWhatTheModeDoesAndWhereCodeRuns() {
        assertEquals("Move Claude to Trusted?", text(R.string.mode_fingerprint_mode, "Claude", "Trusted"))
        assertEquals("Claude will use any app you haven't hidden and run code offline.", text(R.string.mode_up_lead_any_app, "Claude"))
        assertEquals("Claude will act without asking and run code on allowed sites.", text(R.string.mode_up_lead_without_asking, "Claude"))
        assertEquals("Claude will act without asking, use the risky abilities you've turned on and run code on any site.", text(R.string.mode_up_lead_everything, "Claude"))
        assertEquals("Private to Claude", text(R.string.mode_up_files_private, "Claude"))
        assertEquals("Only what you share with Claude", text(R.string.mode_up_phone_data_value, "Claude"))
        assertEquals("Risk level goes to Raised", text(R.string.mode_up_risk_rises, "Raised"))
        assertEquals("Move to Trusted", text(R.string.mode_move_to, "Trusted"))
        assertEquals("No offline sandbox is available. Check the offline APKs in Settings → Modules.", text(R.string.sandbox_none_offline))
        assertEquals("Cancel", text(toMoveUpDismissText(canProceed = true)))
        assertEquals("Close", text(toMoveUpDismissText(canProceed = false)))
    }

    @Test fun turningCodeOnAndOffHasItsOwnSheetWords() {
        fun words(id: Int, args: List<Any>) = text(id, *args.toTypedArray())
        assertEquals("Let Claude run code?" to "Turn on", toMoveUpTitle("Claude", ModeMoveUp.Target.RunCode, ::words) to toMoveUpAction(ModeMoveUp.Target.RunCode, ::words))
        assertEquals("Claude will run code offline.", text(R.string.mode_up_lead_code, "Claude"))
        val trusted = ModeMoveUp.Target.Mode(AgentMode.TRUSTED)
        assertEquals("Move Claude to Trusted?" to "Move to Trusted", toMoveUpTitle("Claude", trusted, ::words) to toMoveUpAction(trusted, ::words))
        val stopsCode = SandboxFilesText("Stop Claude running code?", "Stop running code")
        assertEquals(listOf(stopsCode, stopsCode), listOf(AgentChange.SetCode(false), AgentChange.SetAsksEveryStep(true)).map { toSandboxFilesText("Claude", it, ::words) })
        assertEquals(SandboxFilesText("Move Claude to Careful?", "Move to Careful"), toSandboxFilesText("Claude", AgentChange.UseMode(AgentMode.CAREFUL), ::words))
    }

    @Test fun theMoveDownSheetCountsWhatStops() {
        val jobs = text(R.string.common_running_jobs_one, 1)
        val triggers = text(R.string.sandbox_code_triggers_other, 2)
        assertEquals("Stops 1 running program and 2 code triggers.", text(R.string.sandbox_stops_two, jobs, triggers))
        assertEquals("Stops 3 running programs.", text(R.string.sandbox_stops_one, text(R.string.common_running_jobs_other, 3)))
        assertEquals("Kept for when Claude runs code again", text(R.string.sandbox_keep_line, "Claude"))
        assertEquals("Uninstall in App info to delete 38 files.", text(R.string.sandbox_delete_files_other, 38))
    }

    @Test fun theInternetSheetWarnsThatCodeCanSendDataAnywhere() {
        assertEquals("Allow internet in sandbox?", text(R.string.sandbox_internet_title))
        assertEquals("Code can send data anywhere", text(R.string.sandbox_internet_lead))
        assertEquals("Transfers from code don't ask first or appear in Activity.", text(R.string.sandbox_internet_line))
        assertEquals("Turn on internet", text(R.string.sandbox_internet_turn_on))
    }

    @Test fun theDisconnectSheetHasNoSecondLeadOrButtonForOneAgent() {
        assertEquals("Disconnect", text(R.string.common_disconnect))
        assertEquals(false, "connections_remove" in StringsXml.texts)
        assertEquals(false, "connections_remove_title" in StringsXml.texts)
        assertEquals(false, "connections_remove_line" in StringsXml.texts)
        assertEquals(false, "connections_remove_confirm" in StringsXml.texts)
        assertEquals("Disconnected Claude", text(R.string.feed_disconnected, "Claude"))
    }
}
