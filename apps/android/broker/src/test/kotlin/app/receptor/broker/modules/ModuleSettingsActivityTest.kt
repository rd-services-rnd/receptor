package app.receptor.broker.modules

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class ModuleSettingsActivityTest : ModuleTestBase() {
    private fun install(activity: String) {
        val json = screenDeclaration().dropLast(1) + ""","settingsActivity":"$activity"}"""
        packages.add(SCREEN, json, className = "$SCREEN.Service")
    }

    @Test fun onlyTheApprovedServingModuleSuppliesSwitchCopy() = runBlocking {
        fun declaration(title: String) = screenDeclaration().dropLast(1) + """,
            "switches":[{"id":"settings","interface":"screen/1","title":"$title","description":"Change settings.","level":"severe"}]}
        """.trimIndent()
        fun titles() = modules.listInstalled().flatMap { it.listApprovedSwitches() }.map { it.label.title }
        packages.add(SCREEN, declaration("Phone settings"), className = "$SCREEN.Service")
        packages.add(TEXTS, declaration("Other settings"), className = "$TEXTS.Service")
        modules.rescan()
        assertEquals(emptyList(), titles())
        approve(SCREEN)
        approve(TEXTS)
        assertEquals(listOf("Phone settings"), titles())
        packages.contents[SCREEN to RESOURCE_ID] = declaration("Changed settings").toByteArray()
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(updatedAtMs = 2)
        modules.rescan()
        assertEquals(emptyList(), titles())
        approve(SCREEN)
        assertEquals(listOf("Changed settings"), titles())
    }

    @Test fun settingsRequireTheCurrentApprovedServingPackage() = runBlocking {
        install("$SCREEN.Settings")
        modules.rescan()
        val candidate = modules.listInstalled().single().candidate
        assertNull(modules.findSettingsActivity(candidate))
        approve(SCREEN)
        assertEquals("$SCREEN.Settings", modules.findSettingsActivity(candidate))
        packages.changeSigners(SCREEN, setOf(REPLACEMENT))
        assertNull(modules.findSettingsActivity(candidate))
        modules.rescan()
        assertNull(modules.findSettingsActivity(candidate))
    }

    @Test fun anApprovedModuleCannotOpenAnotherPackagesSettings() = runBlocking {
        install("${SCREEN}extra.Settings")
        approve(SCREEN)
        assertNull(modules.findSettingsActivity(modules.listInstalled().single().candidate))
    }

    @Test fun aNewDestinationNeedsApprovalEvenWhenThePackageIsUnchanged() = runBlocking {
        install("$SCREEN.Settings")
        approve(SCREEN)
        val previous = modules.listInstalled().single().candidate
        packages.contents[SCREEN to RESOURCE_ID] = (screenDeclaration().dropLast(1) + ""","settingsActivity":"$SCREEN.Other"}""").toByteArray()
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(updatedAtMs = 2)
        modules.rescan()
        assertNull(modules.findSettingsActivity(previous))
        val changed = modules.listInstalled().single().candidate
        assertNull(modules.findSettingsActivity(changed))
        approve(SCREEN)
        assertEquals("$SCREEN.Other", modules.findSettingsActivity(changed))
    }
}
