package app.receptor.broker.modules

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.ui.Route
import app.receptor.broker.ui.screens.home.buildModuleUpdatesBanner
import app.receptor.broker.ui.screens.module.ModuleUpdate
import app.receptor.broker.ui.screens.module.ModuleUpdateWords
import app.receptor.broker.ui.screens.module.findModuleUpdatesRoute
import app.receptor.broker.ui.screens.module.toModuleUpdates
import kotlinx.coroutines.runBlocking
import receptor.core.prefs.NoticeKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class ModuleUpdateNoticesTest : ModuleTestBase() {
    private fun text(id: Int, args: List<Any>): String = StringsXml.getText(id).format(*args.toTypedArray())

    private fun notices(known: Map<String, NoticeKind> = emptyMap()) = toModuleUpdateNotices(modules.listInstalled(), known)

    private fun updateScreen(permissions: List<String> = emptyList()) {
        packages.contents[SCREEN to RESOURCE_ID] = screenDeclaration(", \"texts/1\"").toByteArray()
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(requestedPermissions = permissions, updatedAtMs = 2)
    }

    @Test fun anUpdatedModuleThatStillWorksWaitsUntilItIsApproved() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        assertTrue(notices().isEmpty())
        updateScreen()
        modules.rescan()

        assertEquals(mapOf(SCREEN to NoticeKind.Known.MODULE_UPDATED), notices())

        approve(SCREEN)
        assertTrue(notices(mapOf(SCREEN to NoticeKind.Known.MODULE_UPDATED)).isEmpty())
    }

    @Test fun aModuleTurnedOffByItsUpdateKeepsWaitingAcrossLaterScans() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        updateScreen(permissions = listOf("android.permission.CAMERA"))
        modules.rescan()
        val known = notices()
        assertEquals(mapOf(SCREEN to NoticeKind.Known.MODULE_OFF_AFTER_UPDATE), known)

        modules.rescan()

        assertEquals(known, notices(known))
        assertTrue(notices().isEmpty())
    }

    @Test fun aModuleTheOwnerTurnedOffStaysQuietWhenItIsUpdated() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        modules.turnOff(SCREEN)
        updateScreen()
        modules.rescan()

        assertTrue(notices().isEmpty())
    }

    @Test fun turningOffAWaitingModuleClearsItsNotice() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        updateScreen()
        modules.rescan()
        val known = notices()
        modules.turnOff(SCREEN)

        assertTrue(notices(known).isEmpty())
    }

    @Test fun oneWaitingModuleOpensItsPageAndSeveralOpenSettings() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        updateScreen()
        modules.rescan()
        val updates = toModuleUpdates(modules.listInstalled(), notices())

        assertEquals(listOf(SCREEN), updates.map { it.packageName })
        assertEquals(Route.Module(SCREEN), findModuleUpdatesRoute(updates))
        assertEquals(Route.Settings, findModuleUpdatesRoute(updates + updates))
    }

    @Test fun theWordsSayWhetherTheModuleStillWorks() {
        val on = ModuleUpdate(SCREEN, "Screen", isOff = false, setOf(SCREEN))
        val off = on.copy(isOff = true)
        val texts = ModuleUpdate(TEXTS, "Texts", isOff = false, setOf(TEXTS))

        assertEquals(
            ModuleUpdateWords("Screen was updated", "It still works, but its settings wait until you approve the update."),
            ModuleUpdateWords.build(listOf(on), ::text),
        )
        assertEquals(
            ModuleUpdateWords("Screen is off after an update", "Approve the update to turn it back on."),
            ModuleUpdateWords.build(listOf(off), ::text),
        )
        assertEquals(
            ModuleUpdateWords("2 modules were updated", "Approve the updates to Screen and Texts."),
            ModuleUpdateWords.build(listOf(on, texts), ::text),
        )
    }

    @Test fun onlyModulesThatAreOffCanBeDismissed() {
        val on = ModuleUpdate(SCREEN, "Screen", isOff = false, setOf(SCREEN))
        val texts = ModuleUpdate(TEXTS, "Texts", isOff = true, setOf(TEXTS))
        fun labels(updates: List<ModuleUpdate>) = buildModuleUpdatesBanner(updates, review = {}, dismiss = {}, ::text).actions.map { it.text }
        val dismiss = StringsXml.getText(R.string.common_dismiss)

        assertEquals(listOf("Review update"), labels(listOf(on)))
        assertEquals(listOf("Review updates"), labels(listOf(on, texts)))
        assertEquals(listOf("Review update", dismiss), labels(listOf(texts)))
    }
}
