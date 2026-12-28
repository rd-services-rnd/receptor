package app.receptor.broker.ui.screens.module

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import receptor.core.modules.ModuleInterface
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ModuleInterfaceNamesTest {
    private fun names(interfaces: Collection<ModuleInterface>) = listOwnerNameRes(interfaces).map(StringsXml::getText)

    @Test fun everyStandardInterfaceHasItsOwnerName() {
        assertEquals(
            mapOf(
                ModuleInterface.Standard.SCREEN to "screen control",
                ModuleInterface.Standard.SCREEN_PIN to "PIN entry",
                ModuleInterface.Standard.TEXTS to "texts",
                ModuleInterface.Standard.PLACES to "places",
                ModuleInterface.Standard.CODE to "code",
            ),
            ModuleInterface.Standard.entries.associateWith { StringsXml.getText(it.toOwnerNameRes()) },
        )
    }

    @Test fun ownerNamesFollowTheStandardOrderWhateverTheInputOrder() {
        val all = ModuleInterface.Standard.entries.map { it.version }
        assertEquals(listOf("screen control", "PIN entry", "texts", "places", "code"), names(all.reversed()))
    }

    @Test fun anInterfaceThatIsNotStandardIsNotListed() {
        val unknown = assertNotNull(ModuleInterface.find("lights/1"))
        assertEquals(listOf("texts"), names(listOf(unknown, ModuleInterface.Standard.TEXTS.version)))
        assertEquals(emptyList(), names(listOf(unknown)))
    }

    @Test fun noRawInterfaceKeyReachesTheOwner() {
        val shown = names(ModuleInterface.Standard.entries.map { it.version }) +
            String.format(StringsXml.getText(R.string.modules_choose_provider), names(listOf(ModuleInterface.Standard.SCREEN_PIN.version)).single())
        val keys = ModuleInterface.Standard.entries.map { it.version.key }
        assertTrue(shown.none { text -> keys.any { it in text } })
    }

    @Test fun theProviderQuestionNamesTheInterface() {
        assertEquals("Which module should handle PIN entry?", String.format(StringsXml.getText(R.string.modules_choose_provider), "PIN entry"))
    }
}
