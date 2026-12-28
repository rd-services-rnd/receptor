package app.receptor.broker.ui.screens

import app.receptor.broker.sandbox.SandboxSetups
import app.receptor.broker.StringsXml
import kotlin.test.Test
import app.receptor.broker.ui.screens.agent.toProgressText

class AgentSandboxTest {
    @Test fun everyFailureHasOwnerText() {
        SandboxSetups.Failure.entries.forEach {
            val text = toProgressText(SandboxSetups.Progress.Failed(it))
            kotlin.test.assertTrue(StringsXml.getText(text).isNotBlank())
        }
    }
}
