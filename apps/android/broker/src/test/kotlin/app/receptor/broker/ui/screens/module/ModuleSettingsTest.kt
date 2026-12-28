package app.receptor.broker.ui.screens.module

import app.receptor.broker.modules.findModuleSection
import app.receptor.broker.modules.ModuleRow
import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.InstalledModule
import app.receptor.broker.modules.ModuleApproval
import app.receptor.broker.modules.ModuleCandidate
import receptor.core.modules.CodeSlotRules
import receptor.core.modules.DeclarationResult
import receptor.core.modules.ModuleDeclaration
import receptor.core.modules.ModuleDeclarationFailure
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleStatus
import receptor.core.auth.Connection
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot
import receptor.core.sha256Hex
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModuleSettingsTest {
    private val signer = sha256Hex("code-signer")
    private val otherSigner = sha256Hex("other-signer")

    private fun codeRuntime(status: ModuleStatus = ModuleStatus.Off, isApproved: Boolean = status == ModuleStatus.On): InstalledModule {
        val declaration = ModuleDeclaration.parse(
            """{"version":1,"id":"${CodeSlotRules.OFFICIAL_MODULE_ID}","interfaces":["code/1"],"abilities":[
                {"id":"code","title":"Code","description":"Run code in sandboxes.","interface":"code/1","tier":"act"}
            ]}""",
        )
        val pkg = DiscoveredPackage(Wire.FRONT_SHELL_PACKAGE, "Receptor Code", setOf(signer), emptyList(), true, 1, 1)
        val candidate = ModuleCandidate(pkg, DeclarationResult.Valid(declaration), setOf(signer))
        return InstalledModule(candidate, status, isApproved, if (isApproved) setOf(ModuleInterface.Standard.CODE.version) else emptySet())
    }

    private fun codeSlot(
        slot: SandboxSlot,
        status: ModuleStatus = ModuleStatus.Off,
        isApproved: Boolean = status == ModuleStatus.On,
        digests: Set<String> = setOf(signer),
    ): InstalledModule {
        val declaration = ModuleDeclaration.parse(
            """{"version":1,"id":"${CodeSlotRules.OFFICIAL_MODULE_ID}","interfaces":["code/1"],"slot":"${slot.key}","abilities":[]}""",
        )
        val pkg = DiscoveredPackage(slot.packageName, "Receptor Sandbox", digests, emptyList(), slot.hasInternet, 1, 1)
        val candidate = ModuleCandidate(pkg, DeclarationResult.Valid(declaration), digests)
        return InstalledModule(candidate, status, isApproved, emptySet())
    }

    @Test
    fun `the agent name follows the current sandbox and disappears on removal or uid change`() {
        val agent = Connection("id", "client", "Original", "", "", 0, 0, name = "Editor")
        var current: SandboxAssignment? = SandboxAssignment(SandboxSlot.OFFLINE2, 12, "a")
        fun names() = listAssignedNames(listOf(agent), { if (it == agent.id) current else null }) { _, uid -> uid == 12 }
        assertEquals(mapOf(SandboxSlot.OFFLINE2.packageName to "Editor"), names())
        current = SandboxAssignment(SandboxSlot.ONLINE3, 12, "b")
        assertEquals(mapOf(SandboxSlot.ONLINE3.packageName to "Editor"), names())
        current = current.copy(uid = 13)
        assertTrue(names().isEmpty())
        current = null
        assertTrue(names().isEmpty())
    }

    @Test fun sandboxListShowsOnlyInstalledPackagesAndNeverOpensAnUntrustedOne() {
        val installed = mapOf(SandboxSlot.ONLINE1 to 12, SandboxSlot.OFFLINE1 to 13)
        val rows = listSandboxPackages(installed) { slot, uid -> slot == SandboxSlot.ONLINE1 && uid == 12 }
        assertEquals(setOf(SandboxSlot.ONLINE1, SandboxSlot.OFFLINE1), rows.keys)
        assertEquals(SandboxPackage.INSTALLED, rows[SandboxSlot.ONLINE1])
        assertEquals(SandboxPackage.WRONG_KEY, rows[SandboxSlot.OFFLINE1])
        assertEquals(1, rows.values.count { it.canOpen })
    }

    @Test fun theModulesSectionIsAbsentWithoutInstalledModules() {
        assertNull(findModuleSection(emptyList()))
    }

    @Test fun anInstalledModuleWithAnInvalidDeclarationStillAppears() {
        val field = ModuleDeclarationFailure.Field.DOCUMENT
        val reason = ModuleDeclarationFailure.Reason.INVALID
        val candidate = ModuleCandidate(
            DiscoveredPackage("example.module", "Example", emptySet(), emptyList(), false, 1, 1),
            DeclarationResult.Invalid(field, reason), emptySet(),
        )
        val module = InstalledModule(candidate, ModuleStatus.Invalid(field, reason), false, emptySet())

        assertEquals(listOf(ModuleRow(module, listOf(module))), findModuleSection(listOf(module)))
    }

    @Test fun runtimeAndAllEightOfficialSlotsCollapseIntoOneCodeRow() {
        val runtime = codeRuntime(ModuleStatus.Off)
        val slots = SandboxSlot.entries.map { codeSlot(it, ModuleStatus.Off) }
        val installed = (listOf(runtime) + slots).sortedBy { it.candidate.packageName }

        val rows = assertNotNull(findModuleSection(installed))
        assertEquals(1, rows.size)
        val row = rows.single()
        assertEquals(Wire.FRONT_SHELL_PACKAGE, row.primary.candidate.packageName)
        assertEquals(8, row.slots.size)
        assertEquals(R.string.common_off, row.toStatusLabelRes())
    }

    @Test fun aNewlyInstalledSlotInAnApprovedGroupPromptsReviewAndEnablesApproval() {
        val runtime = codeRuntime(ModuleStatus.On, isApproved = true)
        val offline1 = codeSlot(SandboxSlot.OFFLINE1, ModuleStatus.On, isApproved = true)
        val online1 = codeSlot(SandboxSlot.ONLINE1, ModuleStatus.Off, isApproved = false)
        val installed = listOf(runtime, offline1, online1)

        val row = assertNotNull(findModuleSection(installed)).single()
        assertEquals(2, row.slots.size)
        assertEquals(R.string.modules_new_sandbox, row.toStatusLabelRes())

        val review = assertNotNull(ModuleApproval.find(Wire.FRONT_SHELL_PACKAGE, installed.map { it.candidate }))
        val plan = assertNotNull(planModuleAction(row, review, installed, emptyMap(), hasRefusal = false, hasPicks = false))
        assertEquals(R.string.modules_approve_sandbox, plan.labelRes)
        assertTrue(plan.isEnabled)
    }

    @Test fun anAllApprovedCodeGroupShowsOnWithNoApprovalAction() {
        val runtime = codeRuntime(ModuleStatus.On, isApproved = true)
        val offline1 = codeSlot(SandboxSlot.OFFLINE1, ModuleStatus.On, isApproved = true)
        val installed = listOf(runtime, offline1)

        val row = assertNotNull(findModuleSection(installed)).single()
        assertEquals(R.string.common_on, row.toStatusLabelRes())

        val review = assertNotNull(ModuleApproval.find(Wire.FRONT_SHELL_PACKAGE, installed.map { it.candidate }))
        assertNull(planModuleAction(row, review, installed, emptyMap(), hasRefusal = false, hasPicks = false))
    }

    @Test fun aBlockedOrOrphanSlotStaysVisibleAsItsOwnRow() {
        val runtime = codeRuntime(ModuleStatus.On, isApproved = true)
        val validSlot = codeSlot(SandboxSlot.OFFLINE1, ModuleStatus.On, isApproved = true)
        val blockedSlot = codeSlot(SandboxSlot.ONLINE1, ModuleStatus.Blocked, isApproved = false, digests = setOf(otherSigner))

        val rows = assertNotNull(findModuleSection(listOf(runtime, validSlot, blockedSlot)))
        assertEquals(listOf(Wire.FRONT_SHELL_PACKAGE, SandboxSlot.ONLINE1.packageName), rows.map { it.primary.candidate.packageName })
        assertEquals(R.string.common_on, rows[0].toStatusLabelRes())
        assertEquals(R.string.modules_blocked, rows[1].toStatusLabelRes())

        val orphanOnly = assertNotNull(findModuleSection(listOf(validSlot)))
        assertEquals(listOf(SandboxSlot.OFFLINE1.packageName), orphanOnly.map { it.primary.candidate.packageName })
    }

    @Test fun anAppFromAChangedDeveloperIsNeverCalledAnUpdate() {
        val runtime = codeRuntime(ModuleStatus.Blocked, isApproved = true)
        val review = assertNotNull(ModuleApproval.find(Wire.FRONT_SHELL_PACKAGE, listOf(runtime.candidate)))
        val row = ModuleRow(runtime, listOf(runtime))
        val plan = assertNotNull(planModuleAction(row, review, listOf(runtime), emptyMap(), hasRefusal = false, hasPicks = false))
        assertEquals(R.string.modules_approve_app, plan.labelRes)
        assertEquals("Approve this app", StringsXml.getText(plan.labelRes))
    }
}
