package receptor.core.modules

import receptor.core.features.Feature
import receptor.core.features.Features
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleFeaturesTest {
    @Test fun noActiveModulesMapsToBaseFeatures() {
        val features = ModuleFeatures.fromEvaluations(emptyList(), emptyMap())
        Feature.entries.forEach { assertFalse(features.has(it)) }
        assertTrue(features.has(null))
    }

    @Test fun eachStandardInterfaceMapsToItsFeature() {
        val expected = mapOf(
            ModuleInterface.Standard.SCREEN.version to Feature.SCREEN_CONTROL,
            ModuleInterface.Standard.SCREEN_PIN.version to Feature.PIN_UNLOCK,
            ModuleInterface.Standard.TEXTS.version to Feature.TEXT_MESSAGES,
            ModuleInterface.Standard.PLACES.version to Feature.PLACES,
            ModuleInterface.Standard.CODE.version to Feature.CODE,
        )
        for ((iface, feature) in expected) {
            val features = ModuleFeatures.fromInterfaces(setOf(iface))
            for (candidate in Feature.entries) {
                assertTrue(features.has(candidate) == (candidate == feature), "$iface -> $candidate")
            }
        }
    }

    @Test fun unknownInterfacesAndInactiveModulesContributeNoFeatures() {
        val unknown = ModuleInterface("future.api", 1)
        val evals = listOf(
            ModuleEvaluation("pkg.off", ModuleStatus.Off, shouldBlock = false, effectiveInterfaces = emptySet()),
            ModuleEvaluation("pkg.blocked", ModuleStatus.Blocked, shouldBlock = true, effectiveInterfaces = emptySet()),
            ModuleEvaluation("pkg.future", ModuleStatus.On, shouldBlock = false, effectiveInterfaces = setOf(unknown)),
        )
        val features = ModuleFeatures.fromEvaluations(evals, mapOf(unknown to "pkg.future"))
        Feature.entries.forEach { assertFalse(features.has(it)) }
    }

    @Test fun multipleActiveModulesCombineTheirFeatures() {
        val evals = listOf(
            ModuleEvaluation(
                "pkg.screen",
                ModuleStatus.On,
                shouldBlock = false,
                effectiveInterfaces = setOf(ModuleInterface.Standard.SCREEN.version, ModuleInterface.Standard.SCREEN_PIN.version),
            ),
            ModuleEvaluation(
                "pkg.texts",
                ModuleStatus.On,
                shouldBlock = false,
                effectiveInterfaces = setOf(ModuleInterface.Standard.TEXTS.version),
            ),
        )
        val providers = mapOf(
            ModuleInterface.Standard.SCREEN.version to "pkg.screen",
            ModuleInterface.Standard.SCREEN_PIN.version to "pkg.screen",
            ModuleInterface.Standard.TEXTS.version to "pkg.texts",
        )
        val features = ModuleFeatures.fromEvaluations(evals, providers)
        assertFalse(ModuleFeatures.fromEvaluations(evals, emptyMap()).has(Feature.SCREEN_CONTROL))
        assertTrue(features.has(Feature.SCREEN_CONTROL))
        assertTrue(features.has(Feature.PIN_UNLOCK))
        assertTrue(features.has(Feature.TEXT_MESSAGES))
        assertFalse(features.has(Feature.CODE))
        assertFalse(Features.BASE.has(Feature.SCREEN_CONTROL))
    }
}
