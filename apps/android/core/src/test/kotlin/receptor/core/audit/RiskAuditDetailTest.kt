package receptor.core.audit

import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals

class RiskAuditDetailTest {
    private val titles = mapOf(
        RiskyAbilityId.READ_CODES to "Read one-time codes",
        RiskyAbilityId.PASS_CODES to "Pass codes on",
        RiskyAbilityId.PASSWORDS to "Fill password fields",
        RiskyAbilityId.SETTINGS to "Tap in Settings, installers and the Play Store",
        RiskyAbilityId.PERMISSIONS to "Tap on permission screens",
        RiskyAbilityId.FULL_ACCESS to "Full access to every app",
        RiskyAbilityId.UNLOCK_PIN to "Unlock with your PIN",
        RiskyAbilityId.SELF_SCREENS to "Read and tap Receptor's own screens",
        RiskyAbilityId.SELF_APPROVE to "Answer its own requests",
        RiskyAbilityId.CAMERA to "Camera",
    )

    @Test fun `every stored title gives its ability id, bare and with the kept-on ending the broker writes`() {
        titles.forEach { (id, title) ->
            listOf("", RiskAuditDetail.KEPT_ON_SUFFIX).forEach { ending -> assertEquals(RiskAuditDetail.Known(id), RiskAuditDetail.parse(title + ending), title + ending) }
        }
    }

    @Test fun `a title with any other ending, an unknown title, JSON or broken JSON is unknown`() {
        val details = listOf(
            "Fill password fieldsX", "Fill password fields (for 24 hours)", "Fill password fields: timed switch ended",
            "A title from a later build", """{"id":"passwords","title":"Fill password fields"}""", "{not json", "",
        )
        details.forEach { assertEquals(RiskAuditDetail.Unknown, RiskAuditDetail.parse(it), it) }
    }
}
