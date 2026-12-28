package app.receptor.broker

import app.receptor.broker.risk.Risks
import receptor.core.audit.RiskAuditDetail
import kotlin.test.Test
import kotlin.test.assertEquals

class RiskAuditTitlesTest {
    @Test fun `every risky switch title the broker writes into Activity reads back as its ability id`() {
        Risks.Switch.entries.forEach { switch ->
            assertEquals(RiskAuditDetail.Known(switch.ability), RiskAuditDetail.parse(switch.title), switch.title)
            assertEquals(RiskAuditDetail.Known(switch.ability), RiskAuditDetail.parse(switch.title + RiskAuditDetail.KEPT_ON_SUFFIX), switch.title)
        }
    }
}
