package receptor.core.audit

import receptor.core.policy.AgentMode
import receptor.core.policy.ModeView
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SignInDetailTest {
    @Test fun aSignInDetailNamesTheAgentItsClientAndItsMode() {
        assertEquals("Claude (rc_1) mode=careful", SignInDetail.build("Claude", "rc_1", ModeView.Named(AgentMode.CAREFUL)))
    }

    @Test fun theAgentNameAndModeAreReadBackForEveryMode() {
        AgentMode.entries.forEach { mode ->
            val detail = SignInDetail.build("Claude", "rc_1", ModeView.Named(mode))
            assertEquals("Claude", SignInDetail.toAgentName(detail))
            assertEquals(ModeView.Named(mode), SignInDetail.findMode(detail))
        }
    }

    @Test fun anAgentNameKeepsItsOwnBracketsAndModeWords() {
        for (name in listOf("Claude (desktop)", "Claude mode=trusted", "Claude (desktop) mode=trusted (beta)")) {
            val detail = SignInDetail.build(name, "https://client.example/metadata.json", ModeView.Named(AgentMode.READ_ONLY))
            assertEquals(name, SignInDetail.toAgentName(detail))
            assertEquals(ModeView.Named(AgentMode.READ_ONLY), SignInDetail.findMode(detail))
        }
    }

    @Test fun aKeptCustomModeIsReadBackAsCustom() {
        val detail = SignInDetail.build("Claude", "rc_1", ModeView.Custom(sameAs = AgentMode.CAREFUL))
        assertEquals("Claude (rc_1) mode=custom", detail)
        assertEquals(ModeView.Custom(sameAs = null), SignInDetail.findMode(detail))
    }

    @Test fun aDetailWithoutAClientIsAllName() {
        assertEquals("Claude", SignInDetail.toAgentName("Claude"))
    }

    @Test fun aMissingOrUnknownModeIsNoMode() {
        assertNull(SignInDetail.findMode("Claude (rc_1)"))
        assertNull(SignInDetail.findMode("Claude (rc_1) mode=root"))
    }
}
