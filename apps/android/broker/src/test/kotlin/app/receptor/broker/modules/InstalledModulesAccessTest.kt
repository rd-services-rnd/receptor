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

internal class InstalledModulesAccessTest : ModuleTestBase() {
    @Test fun removalAuditsAnEnabledModuleOnceWithItsReason() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.services.clear()

        modules.rescan()
        modules.rescan()

        assertEquals(
            Triple(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(SCREEN, ModuleOffReason.NOT_OFFERED)),
            audit.last(),
        )
        assertEquals(2, audit.size)
    }

    @Test fun anUpdateThatAddsAPermissionTurnsTheModuleOffUntilApprovedAgain() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(requestedPermissions = listOf("android.permission.CAMERA"), updatedAtMs = 2)

        modules.rescan()
        modules.rescan()

        val status = assertIs<ModuleStatus.NeedsReapproval>(modules.listInstalled().single().status)
        assertEquals(setOf("android.permission.CAMERA"), status.change.newPermissions)
        assertEquals(ApprovedModule.State.DISABLED, records.find(SCREEN)?.state)
        assertSame(Features.BASE, modules.features)
        assertEquals(
            listOf(
                Triple(AuditActor.OWNER, AuditAction.MODULE_ON, SCREEN),
                Triple(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(SCREEN, ModuleOffReason.MORE_ANDROID_ACCESS)),
            ),
            audit,
        )
        approve(SCREEN)
        assertEquals(ModuleStatus.On, modules.listInstalled().single().status)
        assertEquals(listOf("android.permission.CAMERA"), records.find(SCREEN)?.access?.permissions)
    }

    @Test fun anUpdateThatAddsInternetNeedsApprovalAndFewerPermissionsDoNot() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(requestedPermissions = listOf("android.permission.CAMERA"))
        approve(SCREEN)
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(requestedPermissions = emptyList(), updatedAtMs = 2)
        modules.rescan()
        assertEquals(ModuleStatus.On, modules.listInstalled().single().status)

        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(hasInternet = true, updatedAtMs = 3)
        modules.rescan()

        assertTrue(assertIs<ModuleStatus.NeedsReapproval>(modules.listInstalled().single().status).change.addsInternet)
        assertEquals(AuditAction.MODULE_OFF, audit.last().second)
    }

    @Test fun anAppAskingForTooManyPermissionsIsRefusedAndOffersNothing() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(hasTooManyPermissions = true, updatedAtMs = 2)

        modules.rescan()

        assertEquals(
            ModuleStatus.Invalid(ModuleDeclarationFailure.Field.PERMISSIONS, ModuleDeclarationFailure.Reason.LIMIT),
            modules.listInstalled().single().status,
        )
        assertSame(Features.BASE, modules.features)
    }

    @Test fun aBlockedModuleRemembersItsEarlierCertificateForTheSheet() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.changeSigners(SCREEN, setOf(REPLACEMENT))

        modules.rescan()

        val module = modules.listInstalled().single()
        assertEquals(setOf(SIGNER), module.approvedSignerDigests)
        assertEquals(setOf(REPLACEMENT), module.candidate.pkg.signerDigests)
    }

    @Test fun aFailedPackageQueryRecordsTheRescanFailure() = runBlocking<Unit> {
        packages.queryFailed = true

        modules.rescan()

        assertEquals(listOf("Module rescan failed"), failures)
    }

    @Test fun everyModuleEverApprovedKeepsCountingWhateverItsStateNow() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        packages.add(TEXTS, screenDeclaration())
        modules.rescan()
        assertFalse(modules.hasApproval(SCREEN))

        approve(SCREEN)
        assertTrue(modules.hasApproval(SCREEN))
        assertFalse(modules.hasApproval(TEXTS))

        modules.turnOff(SCREEN)
        assertTrue(modules.hasApproval(SCREEN))
        packages.changeSigners(SCREEN, setOf(REPLACEMENT))
        modules.rescan()
        assertTrue(modules.hasApproval(SCREEN))
        packages.services.removeAll { it.packageName == SCREEN }
        modules.onPackageRemoved(SCREEN)
        assertTrue(modules.hasApproval(SCREEN))
    }
}
