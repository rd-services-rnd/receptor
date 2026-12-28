package app.receptor.broker.modules

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.modules.ApprovedModule
import receptor.core.modules.ModuleDeclarationFailure
import receptor.core.modules.ModuleDeclarationLimits
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleOffReason
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.ModuleStatus
import receptor.core.sha256Hex
import receptor.core.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal class InstalledModulesProvidersTest : ModuleTestBase() {
    @Test fun aNewlyApprovedModuleDoesNotTakeOverAnInterfaceThatHasAProvider() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        packages.add(TEXTS, screenDeclaration())
        approve(SCREEN)
        approve(TEXTS)

        val key = ModuleInterface.Standard.SCREEN.version
        assertEquals(SCREEN, modules.listInstalled().single { key in it.serving }.candidate.packageName)
        assertEquals(SCREEN, records.listProviders()[key])
    }

    @Test fun anOwnerPickMakesTheNewModuleTheProviderOnlyForThatInterface() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration(", \"screen.pin/1\""))
        packages.add(TEXTS, screenDeclaration(", \"screen.pin/1\""))
        approve(SCREEN)
        modules.rescan()
        val review = assertNotNull(modules.findApproval(TEXTS))
        val screen = ModuleInterface.Standard.SCREEN.version
        val pin = ModuleInterface.Standard.SCREEN_PIN.version

        assertEquals(setOf(screen, pin), modules.listContested(review).keys)
        assertTrue(modules.approve(review, mapOf(screen to TEXTS)))

        assertEquals(TEXTS, records.listProviders()[screen])
        assertEquals(SCREEN, records.listProviders()[pin])
        assertEquals(0, pinSwitchOffs)
    }

    @Test fun aPickForAPackageOutsideTheReviewIsIgnored() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        packages.add(TEXTS, screenDeclaration())
        approve(SCREEN)
        modules.rescan()
        val screen = ModuleInterface.Standard.SCREEN.version

        assertTrue(modules.approve(assertNotNull(modules.findApproval(TEXTS)), mapOf(screen to "test.module.other")))

        assertEquals(SCREEN, records.listProviders()[screen])
    }

    @Test fun whenTheProviderTurnsOffAnotherOnModuleTakesOverAndOtherwiseNoneDoes() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        packages.add(TEXTS, screenDeclaration())
        approve(SCREEN)
        approve(TEXTS)
        val key = ModuleInterface.Standard.SCREEN.version

        assertTrue(modules.turnOff(SCREEN))
        assertEquals(TEXTS, modules.listInstalled().single { key in it.serving }.candidate.packageName)
        assertEquals(TEXTS, records.listProviders()[key])
        assertTrue(modules.features.has(Feature.SCREEN_CONTROL))

        assertTrue(modules.turnOff(TEXTS))
        assertSame(Features.BASE, modules.features)
        assertNull(records.listProviders()[key])
    }

    @Test fun fallbackFollowsPackageNameOrderAndSkipsBlockedModules() = runBlocking<Unit> {
        packages.add("test.module.c", screenDeclaration())
        packages.add("test.module.a", screenDeclaration())
        packages.add("test.module.b", screenDeclaration())
        approve("test.module.c")
        approve("test.module.a")
        approve("test.module.b")
        val key = ModuleInterface.Standard.SCREEN.version
        assertEquals("test.module.c", records.listProviders()[key])

        packages.changeSigners("test.module.c", setOf(REPLACEMENT))
        modules.rescan()

        assertEquals("test.module.a", records.listProviders()[key])
        packages.services.removeAll { it.packageName == "test.module.a" }
        modules.onPackageRemoved("test.module.a")
        assertEquals("test.module.b", records.listProviders()[key])
    }

    @Test fun changingThePinProviderSwitchesUnlockPinOffAndNeverOn() = runBlocking<Unit> {
        packages.add(SCREEN, declaration("screen.pin/1"))
        packages.add(TEXTS, declaration("screen.pin/1"))
        approve(SCREEN)
        assertEquals(0, pinSwitchOffs)
        approve(TEXTS)
        assertEquals(0, pinSwitchOffs)
        val pin = ModuleInterface.Standard.SCREEN_PIN.version

        modules.rescan()
        assertEquals(0, pinSwitchOffs)
        assertTrue(modules.turnOff(SCREEN))
        assertEquals(TEXTS, records.listProviders()[pin])
        assertEquals(1, pinSwitchOffs)
        assertTrue(modules.turnOff(TEXTS))
        assertEquals(2, pinSwitchOffs)
        modules.rescan()
        assertEquals(2, pinSwitchOffs)
    }

    @Test fun approvingAPinModuleWithoutAnotherProviderDoesNotSwitchAnythingOff() = runBlocking<Unit> {
        packages.add(SCREEN, declaration("screen.pin/1"))
        approve(SCREEN)

        assertEquals(0, pinSwitchOffs)
        assertTrue(modules.features.has(Feature.PIN_UNLOCK))
    }

    @Test fun changeNotificationsRunOnTheGivenDispatcherAfterTheWork() = runBlocking<Unit> {
        val thread = java.util.concurrent.atomic.AtomicReference<Thread>()
        val separate = InstalledModules(
            packages, records, { _, _, _ -> }, { }, { }, { thread.set(Thread.currentThread()) },
            Dispatchers.IO.limitedParallelism(1),
        )
        packages.add(SCREEN, screenDeclaration())

        separate.rescan()

        assertNotNull(thread.get())
        assertTrue(thread.get() !== Thread.currentThread())
    }
}
