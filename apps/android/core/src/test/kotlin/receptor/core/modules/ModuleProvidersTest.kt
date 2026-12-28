package receptor.core.modules

import kotlin.test.Test
import kotlin.test.assertEquals

class ModuleProvidersTest {
    private val screen = ModuleInterface.Standard.SCREEN.version
    private val pin = ModuleInterface.Standard.SCREEN_PIN.version
    private val texts = ModuleInterface.Standard.TEXTS.version

    private fun offer(packageName: String, vararg interfaces: ModuleInterface) =
        ModuleProviders.Offer(packageName, interfaces.toSet())

    @Test fun anInterfaceWithNoProviderGoesToTheFirstOfferByPackageName() {
        val chosen = ModuleProviders.select(emptyMap(), listOf(offer("b.module", screen), offer("a.module", screen)))

        assertEquals(mapOf(screen to "a.module"), chosen)
    }

    @Test fun aProviderThatIsStillOfferedIsKeptWhenAnotherModuleJoins() {
        val chosen = ModuleProviders.select(
            mapOf(screen to "b.module"),
            listOf(offer("a.module", screen, texts), offer("b.module", screen)),
        )

        assertEquals(mapOf(screen to "b.module", texts to "a.module"), chosen)
    }

    @Test fun anOwnerPickReplacesTheCurrentProviderOnlyForThatInterface() {
        val chosen = ModuleProviders.select(
            mapOf(screen to "b.module", pin to "b.module"),
            listOf(offer("a.module", screen, pin), offer("b.module", screen, pin)),
            picked = mapOf(screen to "a.module"),
        )

        assertEquals(mapOf(screen to "a.module", pin to "b.module"), chosen)
    }

    @Test fun aPickForAModuleThatDoesNotOfferTheInterfaceIsIgnored() {
        val chosen = ModuleProviders.select(
            mapOf(screen to "b.module"),
            listOf(offer("b.module", screen)),
            picked = mapOf(screen to "a.module"),
        )

        assertEquals(mapOf(screen to "b.module"), chosen)
    }

    @Test fun whenTheProviderLeavesAnotherOfferingModuleTakesOverElseNone() {
        val current = mapOf(screen to "a.module", texts to "a.module")

        val chosen = ModuleProviders.select(current, listOf(offer("c.module", screen), offer("b.module", screen)))

        assertEquals(mapOf(screen to "b.module"), chosen)
    }

    @Test fun nonStandardInterfacesAreNeverProvided() {
        val custom = ModuleInterface.find("custom/1")!!

        assertEquals(emptyMap(), ModuleProviders.select(emptyMap(), listOf(offer("a.module", custom))))
    }
}
