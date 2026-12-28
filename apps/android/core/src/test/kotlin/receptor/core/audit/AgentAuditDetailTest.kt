package receptor.core.audit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AgentAuditDetailTest {
    @Test fun anAgentDetailReadsBackAsTheAgentAndTheSubject() {
        val detail = AgentAuditDetail("Claude", "Location")
        assertEquals("Claude: Location", detail.toStored())
        assertEquals(detail, AgentAuditDetail.find(detail.toStored()))
    }

    @Test fun aDetailWithNoSeparatorOrMoreThanOneIsNotRead() {
        assertNull(AgentAuditDetail.find("Notifications"))
        assertNull(AgentAuditDetail.find("Claude: work: Location"))
        assertNull(AgentAuditDetail.find(": Location"))
        assertNull(AgentAuditDetail.find("Claude: "))
    }

    @Test fun aModeChangeReadsBackAsTheAgentAndBothModes() {
        val change = ModeSetDetail("Claude", "Careful", "Read only")
        assertEquals("Claude: Careful to Read only", change.toStored())
        assertEquals(change, ModeSetDetail.find(change.toStored()))
        assertEquals(ModeSetDetail("Claude", "Careful", "Custom, same as Careful"), ModeSetDetail.find("Claude: Careful to Custom, same as Careful"))
    }

    @Test fun aModeChangeThatDoesNotSplitCleanlyIsNotRead() {
        assertNull(ModeSetDetail.find("Claude: work: Careful to Read only"))
        assertNull(ModeSetDetail.find("Claude: Careful"))
        assertNull(ModeSetDetail.find("Claude: Careful to Trusted to Full access"))
    }
}
