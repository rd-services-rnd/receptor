package app.receptor.broker.modules

import app.receptor.broker.gallery.DemoModules
import receptor.core.features.Feature
import receptor.core.modules.ModuleStatus
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals

class DemoModulesTest {
    private val modules = DemoModules.buildApproved()

    @Test fun `every demo module is on`() {
        assertEquals(
            mapOf("com.example.screen" to ModuleStatus.On, "com.example.code" to ModuleStatus.On, "com.example.pin" to ModuleStatus.On),
            modules.listInstalled().associate { it.candidate.packageName to it.status },
        )
    }

    @Test fun `the demo modules offer code, any app and every risky ability`() {
        assertEquals(
            listOf(true, true, true),
            listOf(Feature.CODE, Feature.SCREEN_CONTROL, Feature.PIN_UNLOCK).map(modules.features::has),
        )
        assertEquals(RiskyAbilityId.entries, modules.features.listRiskyAbilities())
    }
}
