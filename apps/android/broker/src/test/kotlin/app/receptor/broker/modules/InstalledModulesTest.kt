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

internal class InstalledModulesTest : ModuleTestBase() {
    @Test fun anEmptyScanLeavesBaseFeatures() = runBlocking<Unit> {
        modules.rescan()

        assertTrue(modules.listInstalled().isEmpty())
        assertSame(Features.BASE, modules.features)
        assertEquals(0, changes)
    }

    @Test fun discoveryListsAnExportedProtectedModuleAsOff() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        modules.rescan()

        val module = modules.listInstalled().single()
        assertEquals(SCREEN, module.candidate.packageName)
        assertEquals(ModuleStatus.Off, module.status)
        assertSame(Features.BASE, modules.features)
        assertEquals(1, changes)
        modules.rescan()
        assertEquals(1, changes)
    }

    @Test fun ignoresServicesWithTheWrongPermissionOrExportFlag() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration(), permission = "example.permission.OTHER")
        packages.add(TEXTS, declaration("texts/1"), isExported = false)
        modules.rescan()

        assertTrue(modules.listInstalled().isEmpty())
        assertEquals(emptyList(), packages.resourcesRead)
    }

    @Test fun missingMalformedOversizedAndNonUtf8DeclarationsAreInvalid() = runBlocking<Unit> {
        packages.add(SCREEN, "{")
        packages.add(TEXTS, declaration("texts/1"), resourceId = null)
        packages.add("test.module.large", " ".repeat(ModuleDeclarationLimits.MAX_BYTES + 1))
        packages.add("test.module.utf8", "")
        packages.contents["test.module.utf8" to RESOURCE_ID] = byteArrayOf(0xFF.toByte())
        modules.rescan()

        val reasons = modules.listInstalled().associate { it.candidate.packageName to assertIs<ModuleStatus.Invalid>(it.status).reason }
        assertEquals(ModuleDeclarationFailure.Reason.INVALID, reasons[SCREEN])
        assertEquals(ModuleDeclarationFailure.Reason.MISSING, reasons[TEXTS])
        assertEquals(ModuleDeclarationFailure.Reason.LIMIT, reasons["test.module.large"])
        assertEquals(ModuleDeclarationFailure.Reason.INVALID, reasons["test.module.utf8"])
        assertEquals(4, failures.size)
        assertNull(modules.findApproval(SCREEN))
    }

    @Test fun combinesDeclarationsFromSeparateServicesWithinOnePackage() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        packages.add(SCREEN, declaration("screen.pin/1"), resourceId = RESOURCE_ID + 1)
        modules.rescan()

        val review = assertNotNull(modules.findApproval(SCREEN))
        assertTrue(modules.approve(review))

        assertEquals(
            setOf(ModuleInterface.Standard.SCREEN.version, ModuleInterface.Standard.SCREEN_PIN.version),
            records.find(SCREEN)?.interfaces,
        )
        assertTrue(modules.features.has(Feature.SCREEN_CONTROL))
        assertTrue(modules.features.has(Feature.PIN_UNLOCK))
    }

    @Test fun approvesAndTurnsOffWithTheRecordAndAuditEntries() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        modules.rescan()
        val review = assertNotNull(modules.findApproval(SCREEN))

        assertTrue(modules.approve(review))
        val record = assertNotNull(records.find(SCREEN))
        assertEquals(ApprovedModule.State.ENABLED, record.state)
        assertEquals(setOf(SIGNER), record.signerDigests)
        assertEquals(review.primary.parsed?.hash, record.declarationHash)
        assertEquals(setOf("screen"), record.abilities.keys)
        assertEquals(ModuleStatus.On, modules.listInstalled().single().status)
        assertTrue(modules.features.has(Feature.SCREEN_CONTROL))

        assertTrue(modules.turnOff(SCREEN))
        assertFalse(modules.turnOff(SCREEN))
        assertEquals(record.withState(ApprovedModule.State.DISABLED), records.find(SCREEN))
        assertEquals(ModuleStatus.Off, modules.listInstalled().single().status)
        assertSame(Features.BASE, modules.features)
        assertEquals(
            listOf(Triple(AuditActor.OWNER, AuditAction.MODULE_ON, SCREEN), Triple(AuditActor.OWNER, AuditAction.MODULE_OFF, SCREEN)),
            audit,
        )
    }

    @Test fun aCertificateRotationBlocksEvenWhenAndroidRecognisesThePreviousSigner() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.changeSigners(SCREEN, setOf(REPLACEMENT), lineage = setOf(SIGNER, REPLACEMENT))

        modules.rescan()
        modules.rescan()

        assertTrue(SCREEN to SIGNER in packages.signerChecks)
        assertEquals(ModuleStatus.Blocked, modules.listInstalled().single().status)
        assertEquals(ApprovedModule.State.BLOCKED, records.find(SCREEN)?.state)
        assertSame(Features.BASE, modules.features)
        assertEquals(listOf(Triple(AuditActor.SYSTEM, AuditAction.MODULE_BLOCKED, SCREEN)), audit.drop(1))
        packages.changeSigners(SCREEN, setOf(SIGNER))
        modules.rescan()
        assertEquals(ModuleStatus.Blocked, modules.listInstalled().single().status)
        assertSame(Features.BASE, modules.features)
    }

    @Test fun reinstallWithADifferentSignerBlocksTheRetainedApproval() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.services.clear()
        modules.onPackageRemoved(SCREEN)
        assertEquals(ApprovedModule.State.DISABLED, records.find(SCREEN)?.state)

        packages.add(SCREEN, screenDeclaration())
        packages.changeSigners(SCREEN, setOf(REPLACEMENT))
        modules.rescan()

        assertEquals(ModuleStatus.Blocked, modules.listInstalled().single().status)
        assertEquals(ApprovedModule.State.BLOCKED, records.find(SCREEN)?.state)
        assertEquals(
            listOf(
                Triple(AuditActor.OWNER, AuditAction.MODULE_ON, SCREEN),
                Triple(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(SCREEN, ModuleOffReason.REMOVED)),
            ),
            audit,
        )
    }

    @Test fun aChangedCertificateOnARecordThatIsAlreadyOffBlocksWithoutAuditing() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        modules.turnOff(SCREEN)
        val before = audit.toList()
        packages.changeSigners(SCREEN, setOf(REPLACEMENT))

        modules.rescan()

        assertEquals(ApprovedModule.State.BLOCKED, records.find(SCREEN)?.state)
        assertEquals(before, audit)
    }

    @Test fun reinstallingAnEnabledModuleWithAnotherSignerRecordsBlockedNotOff() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        val first = packages.info.getValue(SCREEN)
        packages.info[SCREEN] = first.copy(installedAtMs = 3, updatedAtMs = 3, signerDigests = setOf(REPLACEMENT))

        modules.rescan()

        assertEquals(ApprovedModule.State.BLOCKED, records.find(SCREEN)?.state)
        assertEquals(listOf(AuditAction.MODULE_ON, AuditAction.MODULE_BLOCKED), audit.map { it.second })
    }

    @Test fun anUnavailableCertificateLookupDoesNotRewriteThePin() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.certificateLookupFailed = true

        modules.rescan()

        assertSame(Features.BASE, modules.features)
        assertEquals(ApprovedModule.State.ENABLED, records.find(SCREEN)?.state)
        assertEquals(listOf(AuditAction.MODULE_ON), audit.map { it.second })
        packages.certificateLookupFailed = false
        modules.rescan()
        assertTrue(modules.features.has(Feature.SCREEN_CONTROL))
    }

    @Test fun wideningKeepsPreviouslyApprovedInterfacesAndNeedsReview() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        val record = records.find(SCREEN)
        packages.contents[SCREEN to RESOURCE_ID] = screenDeclaration(", \"texts/1\"").toByteArray()

        modules.rescan()

        assertIs<ModuleStatus.NeedsReapproval>(modules.listInstalled().single().status)
        assertEquals(record, records.find(SCREEN))
        assertTrue(modules.features.has(Feature.SCREEN_CONTROL))
        assertFalse(modules.features.has(Feature.TEXT_MESSAGES))
        assertEquals(listOf(AuditAction.MODULE_ON), audit.map { it.second })
        approve(SCREEN)
        assertTrue(modules.features.has(Feature.TEXT_MESSAGES))
    }

    @Test fun approvalFailsIfTheDeclarationOrPermissionsChangeDuringFingerprint() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        modules.rescan()
        val review = assertNotNull(modules.findApproval(SCREEN))
        packages.contents[SCREEN to RESOURCE_ID] = screenDeclaration(", \"texts/1\"").toByteArray()

        assertFalse(modules.approve(review))
        val changed = assertNotNull(modules.findApproval(SCREEN))
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(requestedPermissions = listOf("android.permission.INTERNET"))
        assertFalse(modules.approve(changed))
        assertNull(records.find(SCREEN))
        assertSame(Features.BASE, modules.features)
        assertEquals(emptyList(), audit)
    }

    @Test fun removalKeepsTheRecordAndReinstallRequiresApproval() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        val record = assertNotNull(records.find(SCREEN))
        packages.services.clear()

        modules.onPackageRemoved(SCREEN)

        assertTrue(modules.listInstalled().isEmpty())
        assertEquals(record.withState(ApprovedModule.State.DISABLED), records.find(SCREEN))
        assertSame(Features.BASE, modules.features)
        assertEquals(ModuleOffReason.toDetail(SCREEN, ModuleOffReason.REMOVED), audit.last().third)
        packages.add(SCREEN, screenDeclaration())
        modules.rescan()
        assertEquals(ModuleStatus.Off, modules.listInstalled().single().status)
        assertSame(Features.BASE, modules.features)
    }

    @Test fun rejectsAnUnobservedReinstallButKeepsApprovalAcrossUpdates() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)

        val firstInstall = packages.info.getValue(SCREEN)
        packages.info[SCREEN] = firstInstall.copy(updatedAtMs = 2)
        modules.rescan()
        assertEquals(ModuleStatus.On, modules.listInstalled().single().status)
        assertTrue(modules.features.has(Feature.SCREEN_CONTROL))

        packages.info[SCREEN] = firstInstall.copy(installedAtMs = 3, updatedAtMs = 3)
        modules.rescan()
        assertEquals(ModuleStatus.Off, modules.listInstalled().single().status)
        assertSame(Features.BASE, modules.features)
        assertEquals(ApprovedModule.State.DISABLED, records.find(SCREEN)?.state)
        assertEquals(firstInstall.installedAtMs, records.find(SCREEN)?.installedAtMs)
        assertEquals(
            listOf(
                Triple(AuditActor.OWNER, AuditAction.MODULE_ON, SCREEN),
                Triple(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(SCREEN, ModuleOffReason.REINSTALLED)),
            ),
            audit,
        )
    }

    @Test fun aFailedPackageQueryDropsAvailabilityWithoutTreatingModulesAsUninstalled() = runBlocking<Unit> {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
        packages.queryFailed = true
        modules.rescan()

        assertSame(Features.BASE, modules.features)
        assertEquals(ApprovedModule.State.ENABLED, records.find(SCREEN)?.state)
        packages.queryFailed = false
        modules.rescan()
        assertTrue(modules.features.has(Feature.SCREEN_CONTROL))
    }

    @Test fun codeApprovalPinsTheRuntimeAndOnlyUnambiguousSlotsInItsGroup() = runBlocking<Unit> {
        val runtime = "test.module.code"
        val one = "test.slot.one"
        val two = "test.slot.two"
        val duplicate = "test.slot.duplicate"
        val foreign = "test.slot.foreign"
        packages.add(runtime, declaration("code/1"))
        packages.add(one, declaration("code/1", ", \"slot\": \"offline1\""))
        packages.add(two, declaration("code/1", ", \"slot\": \"offline2\""))
        packages.add(duplicate, declaration("code/1", ", \"slot\": \"offline2\""))
        packages.add(foreign, declaration("code/1", ", \"slot\": \"offline3\""))
        packages.changeSigners(foreign, setOf(REPLACEMENT))
        modules.rescan()

        assertNull(modules.findApproval(two))
        val review = assertNotNull(modules.findApproval(runtime))
        assertEquals(listOf(runtime, one), review.members.map { it.packageName })
        assertTrue(modules.approve(review))
        assertEquals(listOf(runtime, one).toSet(), records.listAll().map { it.packageName }.toSet())
        assertTrue(modules.features.has(Feature.CODE))

        assertTrue(modules.turnOff(one))
        assertFalse(modules.features.has(Feature.CODE))
        assertTrue(records.listAll().none { it.isEnabled })
    }
}
