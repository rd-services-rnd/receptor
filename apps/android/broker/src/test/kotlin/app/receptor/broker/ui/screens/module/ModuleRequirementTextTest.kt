package app.receptor.broker.ui.screens.module

import app.receptor.broker.StringsXml
import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.modules.ModuleCandidate
import receptor.core.modules.DeclarationResult
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleDeclarationFailure
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleStatus
import receptor.core.modules.ModuleTurnOnRefusal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ModuleRequirementTextTest {
    private val screen = ModuleInterface.Standard.SCREEN.version

    private fun installed(label: String, vararg serving: ModuleInterface): InstalledModule {
        val candidate = ModuleCandidate(
            DiscoveredPackage("example.${label.lowercase()}", label, emptySet(), emptyList(), false, 1, 1),
            DeclarationResult.Invalid(ModuleDeclarationFailure.Field.DOCUMENT, ModuleDeclarationFailure.Reason.INVALID), emptySet(),
        )
        return InstalledModule(candidate, ModuleStatus.On, true, serving.toSet())
    }

    @Test fun aRequirementNamesTheModuleThatHandlesIt() {
        val modules = listOf(installed("Spare"), installed("Screen", screen))

        assertEquals("Screen", findHandlerLabel(screen, modules))
        assertNull(findHandlerLabel(ModuleInterface.Standard.TEXTS.version, modules))
        assertEquals(ModuleNeed.Ready(modules[1]), ModuleNeed.find(screen, modules))
        assertEquals(ModuleNeed.NotInstalled(ModuleInterface.Standard.TEXTS.version), ModuleNeed.find(ModuleInterface.Standard.TEXTS.version, modules))
    }

    @Test fun eachRefusalHasItsOwnPlainWords() {
        assertNull(ModuleTurnOnRefusal.MissingProvider(setOf(screen)).toTextRes())
        assertEquals("These modules need each other.", StringsXml.getText(checkNotNull(ModuleTurnOnRefusal.Loop.toTextRes())))
        assertEquals("This would make a chain of more than three modules.", StringsXml.getText(checkNotNull(ModuleTurnOnRefusal.ChainTooLong.toTextRes())))
    }

    @Test fun aNeededModuleThatIsInstalledButOffSaysToTurnItOnFirst() {
        val declaration = ModuleDeclaration.parse("""{"version":1,"id":"test.module","interfaces":["screen/1"],"abilities":[]}""")
        val off = installed("Screen").let { it.copy(candidate = it.candidate.copy(declaration = DeclarationResult.Valid(declaration)), status = ModuleStatus.Off) }
        assertEquals(ModuleNeed.TurnOnFirst(off), ModuleNeed.find(screen, listOf(off)))
    }
}
