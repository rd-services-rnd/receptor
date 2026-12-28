package receptor.core.sandbox

import receptor.core.files.ViewOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SandboxCallRulesTest {
    @Test fun onlyARunAppendsTheAttachBinder() {
        assertEquals(setOf(SandboxCall.RUN, SandboxCall.EGRESS_ATTACH), SandboxCall.entries.filter(SandboxCallRules::takesBinder).toSet())
        assertEquals(listOf(SandboxCall.RUN), SandboxCall.entries.filter(SandboxCallRules::takesAttach))
    }

    @Test fun requestsAndFramesAreCappedInBytes() {
        val big = "x".repeat(CodeSandboxLimits.REQUEST_MAX_BYTES + 1)
        assertFailsWith<IllegalArgumentException> { SandboxCallRules.requireRequestFits(big) }
        SandboxCallRules.requireRequestFits(big.dropLast(1))
        val frame = "x".repeat(CodeSandboxLimits.RUN_FRAME_MAX_BYTES)
        assertTrue(SandboxCallRules.admitsFrame(frame))
        assertFalse(SandboxCallRules.admitsFrame(frame + "x"))
        assertFalse(SandboxCallRules.admitsFrame("é".repeat(CodeSandboxLimits.RUN_FRAME_MAX_BYTES / 2 + 1)))
    }

    @Test fun aViewsBytesAreCappedByItsOutcome() {
        val text = ViewOutcome.Text(1, 10, more = false, cut = false)
        val image = ViewOutcome.Image("p.png", "image/png", 1, 1, 1, 1)
        assertTrue(SandboxCallRules.admitsView(text, CodeSandboxLimits.VIEW_TEXT_MAX_BYTES))
        assertFalse(SandboxCallRules.admitsView(text, CodeSandboxLimits.VIEW_TEXT_MAX_BYTES + 1))
        assertTrue(SandboxCallRules.admitsView(image, CodeSandboxLimits.VIEW_MAX_BYTES))
        assertFalse(SandboxCallRules.admitsView(image, CodeSandboxLimits.VIEW_MAX_BYTES + 1))
    }
}
