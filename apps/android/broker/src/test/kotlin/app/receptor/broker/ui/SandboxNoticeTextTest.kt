package app.receptor.broker.ui

import app.receptor.broker.StringsXml
import receptor.core.policy.CodeAccess
import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxNoticeTextTest {
    private fun text(notice: SandboxNotice) = buildSandboxNoticeText(notice) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    @Test fun aSecondSetupSaysTheAgentsSandboxIsStillBeingSetUp() {
        assertEquals("Claude's sandbox is still being set up. Choose again when it finishes.", text(SandboxNotice.SetupStillRunning("Claude")))
    }

    @Test fun noRoomNamesTheInternetSettingAndNeverASlot() {
        assertEquals("No offline sandbox is available. Check the offline APKs in Settings → Modules.", text(SandboxNotice.NoSlot(CodeAccess.OFFLINE)))
        assertEquals("No online sandbox is available. Check the online APKs in Settings → Modules.", text(SandboxNotice.NoSlot(CodeAccess.ONLINE)))
    }
}
