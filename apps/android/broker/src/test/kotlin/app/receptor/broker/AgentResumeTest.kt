package app.receptor.broker

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AgentResumeTest {
    private val resumeCall = "resumeFromOwner("

    @Test fun theResumeRunsOnlyAfterTheFingerprintIsGiven() {
        val text = BrokerSourceTree.get("AgentResume.kt").readText()
        val ask = text.indexOf("fp.ask(")

        assertTrue(ask >= 0 && text.indexOf(resumeCall) > ask)
    }

    @Test fun thePromptNamesTheAgent() {
        assertEquals("Resume beta?", StringsXml.texts.getValue("connections_resume_fingerprint").format("beta"))
    }
}
