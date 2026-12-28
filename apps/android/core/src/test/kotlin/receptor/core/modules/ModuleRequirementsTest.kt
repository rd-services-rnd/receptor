package receptor.core.modules

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModuleRequirementsTest {
    private val screen = ModuleInterface.Standard.SCREEN.version
    private val pin = ModuleInterface.Standard.SCREEN_PIN.version
    private val texts = ModuleInterface.Standard.TEXTS.version
    private val code = ModuleInterface.Standard.CODE.version

    private fun node(packageName: String, serves: ModuleInterface, vararg requires: ModuleInterface) =
        ModuleNode(packageName, setOf(serves), requires.toSet())

    @Test fun aModuleStaysWhileEveryRequirementHasAProvider() {
        val selection = ModuleRequirements.select(emptyMap(), listOf(node("a", screen), node("b", pin, screen)))

        assertEquals(mapOf(screen to "a", pin to "b"), selection.providers)
        assertEquals(emptyList(), selection.unmet)
    }

    @Test fun losingTheOnlyProviderTurnsOffDependentsDownTheChain() {
        val selection = ModuleRequirements.select(
            mapOf(screen to "a", pin to "b", texts to "c"),
            listOf(node("b", pin, screen), node("c", texts, pin), node("d", code)),
        )

        assertEquals(mapOf(code to "d"), selection.providers)
        assertEquals(listOf("b", "c"), selection.unmet)
    }

    @Test fun anotherModuleTakesOverBeforeAnyDependentTurnsOff() {
        val selection = ModuleRequirements.select(
            mapOf(screen to "a", pin to "b"),
            listOf(node("b", pin, screen), node("z", screen)),
        )

        assertEquals(mapOf(screen to "z", pin to "b"), selection.providers)
        assertEquals(emptyList(), selection.unmet)
    }

    @Test fun whenTheFirstSuccessorLosesItsOwnRequirementTheNextOneTakesOver() {
        val selection = ModuleRequirements.select(
            emptyMap(),
            listOf(node("a", screen, texts), node("b", screen), node("c", pin, screen)),
        )

        assertEquals(mapOf(screen to "b", pin to "c"), selection.providers)
        assertEquals(listOf("a"), selection.unmet)
    }

    @Test fun aTakeoverThatLeavesALoopOrTooLongAChainTurnsThoseModulesOff() {
        val loop = ModuleRequirements.select(emptyMap(), listOf(node("a", screen, pin), node("b", pin, screen), node("c", texts)))
        assertEquals(mapOf(texts to "c"), loop.providers)
        assertEquals(listOf("a", "b"), loop.unmet)

        val long = ModuleRequirements.select(
            emptyMap(),
            listOf(node("a", screen, pin), node("b", pin, texts), node("c", texts, code), node("d", code)),
        )
        assertEquals(mapOf(pin to "b", texts to "c", code to "d"), long.providers)
        assertEquals(listOf("a"), long.unmet)
    }

    @Test fun dependentsAreListedBeforeTheProviderTurnsOff() {
        val on = listOf(node("a", screen), node("b", pin, screen), node("c", texts, pin))
        val current = mapOf(screen to "a", pin to "b", texts to "c")

        assertEquals(listOf("b", "c"), ModuleRequirements.listDependents(current, on, setOf("a")))
        assertEquals(listOf("c"), ModuleRequirements.listDependents(current, on, setOf("b")))
        assertEquals(emptyList(), ModuleRequirements.listDependents(current, on + node("z", screen), setOf("a")))
    }

    @Test fun turningOnNeedsAnOnProviderForEveryRequirement() {
        val joining = listOf(node("b", pin, screen, texts))

        assertEquals(
            ModuleTurnOnRefusal.MissingProvider(setOf(screen, texts)),
            ModuleRequirements.findTurnOnRefusal(emptyMap(), emptyList(), joining),
        )
        assertEquals(
            ModuleTurnOnRefusal.MissingProvider(setOf(texts)),
            ModuleRequirements.findTurnOnRefusal(mapOf(screen to "a"), listOf(node("a", screen)), joining),
        )
        assertNull(ModuleRequirements.findTurnOnRefusal(emptyMap(), listOf(node("a", screen), node("c", texts)), joining))
    }

    @Test fun aModuleCannotBeItsOwnRequirementThroughItsEarlierApproval() {
        assertEquals(
            ModuleTurnOnRefusal.MissingProvider(setOf(pin)),
            ModuleRequirements.findTurnOnRefusal(mapOf(pin to "a"), listOf(node("a", pin)), listOf(node("a", screen, pin))),
        )
    }

    @Test fun turningOnIsRefusedWhenTheRequirementsLeadBackToTheModule() {
        val on = listOf(node("a", screen), node("b", pin, screen))

        assertEquals(
            ModuleTurnOnRefusal.Loop,
            ModuleRequirements.findTurnOnRefusal(mapOf(screen to "a", pin to "b"), on, listOf(node("a", screen, pin))),
        )
    }

    @Test fun aChainHoldsAtMostThreeModules() {
        val two = listOf(node("a", screen), node("b", pin, screen))
        assertNull(ModuleRequirements.findTurnOnRefusal(emptyMap(), two, listOf(node("c", texts, pin))))

        val three = two + node("c", texts, pin)
        assertEquals(
            ModuleTurnOnRefusal.ChainTooLong,
            ModuleRequirements.findTurnOnRefusal(emptyMap(), three, listOf(node("d", code, texts))),
        )
    }

    @Test fun changingAProviderCannotLengthenAnExistingChainPastThree() {
        val on = listOf(node("a", screen), node("b", pin, screen), node("c", texts, pin), node("x", code))

        assertEquals(
            ModuleTurnOnRefusal.ChainTooLong,
            ModuleRequirements.findTurnOnRefusal(emptyMap(), on, listOf(node("a", screen, code))),
        )
        assertEquals(
            ModuleTurnOnRefusal.ChainTooLong,
            ModuleRequirements.findTurnOnRefusal(mapOf(screen to "a"), on, listOf(node("e", screen, code)), mapOf(screen to "e")),
        )
        assertNull(ModuleRequirements.findTurnOnRefusal(mapOf(screen to "a"), on, listOf(node("e", screen, code))))
    }
}
