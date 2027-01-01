package app.receptor.broker.approval

import app.receptor.broker.R
import app.receptor.broker.risk.Risks
import app.receptor.broker.StringsXml
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkInAppRequestTextTest {
    @Test
    fun `the Health Connect request says agents can delete single entries`() {
        assertEquals("Agents can delete single entries in Health Connect.", StringsXml.getText(R.string.approval_work_in_app_press_health).format("Health Connect"))
    }
}
