package app.receptor.broker.modules

import app.receptor.broker.abilities.CallGrantRequests
import kotlinx.coroutines.runBlocking
import receptor.core.cli.Reason
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.features.Feature
import receptor.core.modules.ApprovedModule
import receptor.core.modules.CodeSlotRules
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleOffReason
import receptor.core.modules.ModuleStatus
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class InstalledModulesCodeTest : ModuleTestBase() {
    private val code = ModuleInterface.Standard.CODE
    private val runtime = Wire.FRONT_SHELL_PACKAGE
    private val offline1 = SandboxSlot.OFFLINE1.packageName
    private val offline2 = SandboxSlot.OFFLINE2.packageName
    private val online1 = SandboxSlot.ONLINE1.packageName

    private fun runtimeDeclaration(id: String = CodeSlotRules.OFFICIAL_MODULE_ID, extraFields: String = "") =
        """{"version":1,"id":"$id","interfaces":["code/1"],"abilities":[
            {"id":"code","title":"Code","description":"Run code in sandboxes.","interface":"code/1","tier":"act"}
        ]$extraFields}""".trimIndent()

    private fun slotDeclaration(slot: String, id: String = CodeSlotRules.OFFICIAL_MODULE_ID) =
        """{"version":1,"id":"$id","interfaces":["code/1"],"slot":"$slot","abilities":[]}"""

    private fun addRuntime(packageName: String = runtime, id: String = CodeSlotRules.OFFICIAL_MODULE_ID, extraFields: String = "") {
        packages.add(
            packageName,
            runtimeDeclaration(id, extraFields),
            hasInternet = true,
            className = RUNTIME_SERVICE,
        )
    }

    private fun addSlot(
        packageName: String,
        slot: SandboxSlot,
        hasInternet: Boolean = slot.hasInternet,
        id: String = CodeSlotRules.OFFICIAL_MODULE_ID,
        className: String = SandboxBinder.MODULE_SERVICE,
    ) {
        packages.add(packageName, slotDeclaration(slot.key, id), hasInternet = hasInternet, className = className)
    }

    @Test fun installedSandboxNeedsCodeApprovalBeforeUse() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE1)
        modules.rescan()

        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        val refusal = CallGrantRequests.buildSandboxRefusal(modules, "Owner", "Agent", offline1)
        assertEquals(Reason.NO_SANDBOX, refusal.reason)
        assertEquals(
            "receptor: no-sandbox: Code needs approval.\nhint: Owner can approve Code in Receptor under Settings → Modules.\n",
            refusal.text,
        )

        assertTrue(modules.approve(assertNotNull(modules.findApproval(runtime))))
        assertNotNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        val missing = CallGrantRequests.buildSandboxRefusal(modules, "Owner", "Agent", null)
        assertTrue(missing.text.contains("No sandbox is available for Agent."))
    }

    @Test fun runtimeAndSlotsApproveTogetherUnderOneReviewAndResolveEndpoints() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE1)
        addSlot(online1, SandboxSlot.ONLINE1)
        modules.rescan()

        val review = assertNotNull(modules.findApproval(runtime))
        assertEquals(listOf(runtime, offline1, online1), review.members.map { it.packageName })
        assertTrue(modules.approve(review))

        assertTrue(modules.features.has(Feature.CODE))
        assertEquals(runtime, modules.findProvider(code.version)?.packageName)
        val runtimeEndpoint = assertNotNull(modules.findEndpoint(code))
        assertEquals(runtime, runtimeEndpoint.pkg.packageName)
        assertEquals(RUNTIME_SERVICE, runtimeEndpoint.service.className)
        assertEquals(ModuleAbility.Tier.ACT, runtimeEndpoint.approvedTier)

        val offlineEndpoint = assertNotNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertEquals(offline1, offlineEndpoint.pkg.packageName)
        assertEquals(SandboxBinder.MODULE_SERVICE, offlineEndpoint.service.className)
        assertEquals(setOf(SIGNER), offlineEndpoint.pinnedDigests)
        assertEquals(ModuleAbility.Tier.ACT, offlineEndpoint.approvedTier)

        val onlineEndpoint = assertNotNull(modules.findSlotEndpoint(SandboxSlot.ONLINE1))
        assertEquals(online1, onlineEndpoint.pkg.packageName)
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE2))
        assertEquals(
            listOf(
                Triple(AuditActor.OWNER, AuditAction.MODULE_ON, runtime),
                Triple(AuditActor.OWNER, AuditAction.MODULE_ON, offline1),
                Triple(AuditActor.OWNER, AuditAction.MODULE_ON, online1),
            ),
            audit,
        )
    }

    @Test fun runtimeApprovedAloneWithNoSlotsProvidesCodeAndHasNoSlotEndpoints() = runBlocking<Unit> {
        addRuntime()
        approve(runtime)

        assertTrue(modules.features.has(Feature.CODE))
        assertEquals(runtime, modules.findProvider(code.version)?.packageName)
        assertNotNull(modules.findEndpoint(code))
        assertTrue(SandboxSlot.entries.all { modules.findSlotEndpoint(it) == null })
    }

    @Test fun laterSlotInstallationKeepsApprovedMembersUsableUntilGroupReapprovalPinsIt() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE1)
        approve(runtime)
        val auditBefore = audit.toList()

        addSlot(online1, SandboxSlot.ONLINE1)
        modules.rescan()

        assertTrue(modules.features.has(Feature.CODE))
        assertNotNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertNull(modules.findSlotEndpoint(SandboxSlot.ONLINE1))
        assertEquals(ModuleStatus.On, modules.listInstalled().single { it.candidate.packageName == runtime }.status)
        assertEquals(ModuleStatus.On, modules.listInstalled().single { it.candidate.packageName == offline1 }.status)
        assertEquals(ModuleStatus.Off, modules.listInstalled().single { it.candidate.packageName == online1 }.status)

        val review = assertNotNull(modules.findApproval(runtime))
        assertEquals(listOf(runtime, offline1, online1), review.members.map { it.packageName })
        assertTrue(modules.approve(review))

        assertNotNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertEquals(online1, modules.findSlotEndpoint(SandboxSlot.ONLINE1)?.pkg?.packageName)
        assertEquals(
            auditBefore + Triple(AuditActor.OWNER, AuditAction.MODULE_ON, online1),
            audit,
        )
    }

    @Test fun slotReinstallClearsOnlyThatSlotEndpointWhileInPlaceUpdateKeepsIt() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE1)
        addSlot(online1, SandboxSlot.ONLINE1)
        approve(runtime)

        val original = packages.info.getValue(offline1)
        packages.info[offline1] = original.copy(updatedAtMs = 2)
        modules.rescan()
        assertEquals(2L, modules.findSlotEndpoint(SandboxSlot.OFFLINE1)?.pkg?.updatedAtMs)

        packages.info[offline1] = original.copy(installedAtMs = 3, updatedAtMs = 3)
        modules.rescan()

        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertNotNull(modules.findSlotEndpoint(SandboxSlot.ONLINE1))
        assertTrue(modules.features.has(Feature.CODE))
        assertEquals(ApprovedModule.State.DISABLED, records.find(offline1)?.state)
        assertEquals(
            Triple(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(offline1, ModuleOffReason.REINSTALLED)),
            audit.last(),
        )
    }

    @Test fun staleGroupReviewIsRejectedWhenASlotChangesBeforeApproval() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE1)
        modules.rescan()
        val review = assertNotNull(modules.findApproval(runtime))

        addSlot(online1, SandboxSlot.ONLINE1)
        assertFalse(modules.approve(review))
        assertTrue(records.listAll().isEmpty())
        assertFalse(modules.features.has(Feature.CODE))
        assertTrue(audit.isEmpty())
    }

    @Test fun addingAnAndroidPermissionToASlotRevokesAndClearsItsEndpoint() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE1)
        approve(runtime)

        packages.info[offline1] = packages.info.getValue(offline1).copy(
            requestedPermissions = listOf("android.permission.CAMERA"),
            updatedAtMs = 2,
        )
        modules.rescan()

        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertIs<ModuleStatus.NeedsReapproval>(modules.listInstalled().single { it.candidate.packageName == offline1 }.status)
        assertEquals(ApprovedModule.State.DISABLED, records.find(offline1)?.state)
        assertTrue(modules.features.has(Feature.CODE))
        assertEquals(
            Triple(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(offline1, ModuleOffReason.MORE_ANDROID_ACCESS)),
            audit.last(),
        )

        packages.info[offline1] = packages.info.getValue(offline1).copy(hasInternet = true, updatedAtMs = 3)
        modules.rescan()
        assertNull(modules.findApproval(offline1))
        val runtimeOnlyReview = assertNotNull(modules.findApproval(runtime))
        assertEquals(listOf(runtime), runtimeOnlyReview.members.map { it.packageName })
    }

    @Test fun changingAnApprovedSlotClearsBothOldAndNewSlotEndpoints() = runBlocking<Unit> {
        val thirdPartyRuntime = "test.code.runtime"
        val thirdPartySlot = "test.code.slot"
        addRuntime(thirdPartyRuntime, id = "test.code")
        addSlot(thirdPartySlot, SandboxSlot.OFFLINE1, hasInternet = false, id = "test.code")
        approve(thirdPartyRuntime)
        assertEquals(thirdPartySlot, modules.findSlotEndpoint(SandboxSlot.OFFLINE1)?.pkg?.packageName)

        packages.contents[thirdPartySlot to RESOURCE_ID] = slotDeclaration(SandboxSlot.OFFLINE2.key, id = "test.code").toByteArray()
        modules.rescan()

        val status = assertIs<ModuleStatus.NeedsReapproval>(modules.listInstalled().single { it.candidate.packageName == thirdPartySlot }.status)
        assertTrue(status.change.hasChangedSlot)
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE2))
    }

    @Test fun aDuplicateSlotClaimInstalledLaterLeavesThatSlotUnavailable() = runBlocking<Unit> {
        val thirdPartyRuntime = "test.code.runtime"
        val slotA = "test.code.slota"
        val slotB = "test.code.slotb"
        val otherSlot = "test.code.other"
        addRuntime(thirdPartyRuntime, id = "test.code")
        addSlot(slotA, SandboxSlot.OFFLINE1, hasInternet = false, id = "test.code")
        addSlot(otherSlot, SandboxSlot.OFFLINE2, hasInternet = false, id = "test.code")
        approve(thirdPartyRuntime)
        assertEquals(slotA, modules.findSlotEndpoint(SandboxSlot.OFFLINE1)?.pkg?.packageName)

        addSlot(slotB, SandboxSlot.OFFLINE1, hasInternet = false, id = "test.code")
        modules.rescan()

        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertEquals(otherSlot, modules.findSlotEndpoint(SandboxSlot.OFFLINE2)?.pkg?.packageName)
        assertNull(modules.findApproval(slotA))
        assertNull(modules.findApproval(slotB))
    }

    @Test fun officialPackageToSlotAndNetworkRulesAndBlankServiceClassAreEnforced() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE2, hasInternet = false)
        addSlot(offline2, SandboxSlot.OFFLINE2, hasInternet = true)
        addSlot(online1, SandboxSlot.ONLINE1, hasInternet = false)
        addSlot("test.foreign.slot", SandboxSlot.OFFLINE3, hasInternet = false)
        addSlot(SandboxSlot.OFFLINE4.packageName, SandboxSlot.OFFLINE4, hasInternet = false, className = "")
        modules.rescan()

        val review = assertNotNull(modules.findApproval(runtime))
        assertEquals(listOf(runtime, SandboxSlot.OFFLINE4.packageName), review.members.map { it.packageName })
        assertTrue(modules.approve(review))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE2))
        assertNull(modules.findSlotEndpoint(SandboxSlot.ONLINE1))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE3))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE4))
    }

    @Test fun wrongSignerBlocksAffectedMemberAndRuntimeCannotBeReplacedByASlot() = runBlocking<Unit> {
        val zRuntime = "z.code.runtime"
        val aSlot = "a.code.slot"
        addRuntime(zRuntime, id = "test.code")
        addSlot(aSlot, SandboxSlot.OFFLINE1, hasInternet = false, id = "test.code")
        approve(zRuntime)
        assertTrue(modules.features.has(Feature.CODE))
        assertEquals(zRuntime, modules.findProvider(code.version)?.packageName)

        packages.changeSigners(zRuntime, setOf(REPLACEMENT))
        modules.rescan()

        assertFalse(modules.features.has(Feature.CODE))
        assertNull(modules.findProvider(code.version))
        assertNull(modules.findEndpoint(code))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertEquals(ApprovedModule.State.BLOCKED, records.find(zRuntime)?.state)
    }

    @Test fun removingTheRuntimeDropsCodeEvenWhenAnApprovedSlotSortsFirst() = runBlocking<Unit> {
        val zRuntime = "z.code.runtime"
        val aSlot = "a.code.slot"
        addRuntime(zRuntime, id = "test.code")
        addSlot(aSlot, SandboxSlot.OFFLINE1, hasInternet = false, id = "test.code")
        approve(zRuntime)

        packages.services.removeAll { it.packageName == zRuntime }
        modules.onPackageRemoved(zRuntime)

        assertFalse(modules.features.has(Feature.CODE))
        assertNull(modules.findProvider(code.version))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
    }

    @Test fun turningOffTheRuntimeTurnsOffEverySlotAndClearsAllEndpoints() = runBlocking<Unit> {
        addRuntime()
        addSlot(offline1, SandboxSlot.OFFLINE1)
        addSlot(online1, SandboxSlot.ONLINE1)
        approve(runtime)
        audit.clear()

        assertTrue(modules.turnOff(runtime))

        assertFalse(modules.features.has(Feature.CODE))
        assertNull(modules.findProvider(code.version))
        assertNull(modules.findEndpoint(code))
        assertNull(modules.findSlotEndpoint(SandboxSlot.OFFLINE1))
        assertNull(modules.findSlotEndpoint(SandboxSlot.ONLINE1))
        assertTrue(records.listAll().none { it.isEnabled })
        assertEquals(
            setOf(
                Triple(AuditActor.OWNER, AuditAction.MODULE_OFF, runtime),
                Triple(AuditActor.OWNER, AuditAction.MODULE_OFF, offline1),
                Triple(AuditActor.OWNER, AuditAction.MODULE_OFF, online1),
            ),
            audit.toSet(),
        )
    }

    private companion object {
        const val RUNTIME_SERVICE = "app.receptor.runtime.CodeModuleService"
    }
}
