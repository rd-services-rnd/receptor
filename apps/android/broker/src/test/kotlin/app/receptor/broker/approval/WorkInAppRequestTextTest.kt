package app.receptor.broker.approval

import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkInAppRequestTextTest {
    @Test
    fun `the Health Connect request says agents can delete single entries but not change access or delete all data unless permission screens are on`() {
        assertEquals(
            "Taps in Health Connect can delete single entries. " +
                "Unless “Tap on permission screens” is on, they can't change apps' access or delete all data.",
            StringsXml.getText(R.string.approval_work_in_app_press_health).format("Health Connect", Risks.Switch.PERMISSIONS.title),
        )
    }
}
