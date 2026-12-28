package app.receptor.broker.modules

import app.receptor.broker.StringsXml
import app.receptor.broker.ui.screens.home.buildModuleOffWithOtherCard
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class ModuleOffWithOtherTest : ModuleTestBase() {
    private fun find(known: Map<String, String> = emptyMap()) = toModulesOffWithOther(modules.listInstalled(), known)

    private fun listReady(known: Map<String, String>) =
        listModulesReadyToReturn(modules.listInstalled(), known).map { it.module.candidate.packageName to it.other.candidate.packageName }

    private suspend fun approveBoth() {
        packages.add(SCREEN, screenDeclaration())
        packages.add(PIN, declaration("screen.pin/1", ""","requires":["screen/1"]"""))
        approve(SCREEN)
        approve(PIN)
    }

    private fun updateScreenWithMoreAccess() {
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(requestedPermissions = listOf("android.permission.CAMERA"), updatedAtMs = 2)
    }

    @Test fun `a module that lost the one it needs is offered again once that one is back`() = runBlocking<Unit> {
        approveBoth()
        updateScreenWithMoreAccess()
        modules.rescan()
        val known = find()
        assertEquals(mapOf(PIN to SCREEN), known)
        assertTrue(listReady(known).isEmpty())

        approve(SCREEN)
        assertEquals(known, find(known))
        assertEquals(listOf(PIN to SCREEN), listReady(known))

        approve(PIN)
        assertTrue(find(known).isEmpty())
    }

    @Test fun `a module that lost one from another developer waits for it too`() = runBlocking<Unit> {
        approveBoth()
        packages.changeSigners(SCREEN, setOf("b".repeat(64)))
        modules.rescan()
        assertEquals(mapOf(PIN to SCREEN), find())
    }

    @Test fun `turning a module off by hand leaves no card for the ones that needed it`() = runBlocking<Unit> {
        approveBoth()
        modules.turnOff(SCREEN)
        assertTrue(find().isEmpty())
    }

    @Test fun `the card names both modules`() = runBlocking<Unit> {
        approveBoth()
        val installed = modules.listInstalled().associateBy { it.candidate.packageName }
        val off = ModuleOffWithOther(installed.getValue(PIN), installed.getValue(SCREEN))
        val card = buildModuleOffWithOtherCard(off, {}, {}) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }
        assertEquals("$PIN is still off", card.title)
        assertEquals("It turned off with $SCREEN. Turn it on if you want agents to use it.", card.text)
        assertEquals(listOf("Review", "Dismiss"), card.actions.map { it.text })
    }
}
