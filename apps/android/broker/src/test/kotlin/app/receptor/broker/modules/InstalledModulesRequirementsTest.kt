package app.receptor.broker.modules

import app.receptor.broker.risk.Risks
import receptor.core.policy.RiskyAbilityId
import receptor.core.prefs.StoredKey
import receptor.core.prefs.StoredModule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.features.Feature
import receptor.core.modules.ApprovedModule
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleStatus
import receptor.core.modules.ModuleTurnOnRefusal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class InstalledModulesRequirementsTest : ModuleTestBase() {
    private val screen = ModuleInterface.Standard.SCREEN.version
    private val pin = ModuleInterface.Standard.SCREEN_PIN.version

    private fun moduleText(serves: String, vararg requires: String): String {
        val list = requires.joinToString(",") { "\"$it\"" }
        return declaration(serves, if (requires.isEmpty()) "" else ""","requires":[$list]""")
    }

    private fun add(packageName: String, serves: String, vararg requires: String) =
        packages.add(packageName, moduleText(serves, *requires))

    private fun update(packageName: String, serves: String, vararg requires: String) {
        packages.contents[packageName to RESOURCE_ID] = moduleText(serves, *requires).toByteArray()
    }

    private fun addChain() {
        add(SCREEN, "screen/1")
        add(PIN, "screen.pin/1", "screen/1")
        add(TEXTS, "texts/1", "screen.pin/1")
    }

    private suspend fun approveChain() {
        addChain()
        approve(SCREEN)
        approve(PIN)
        approve(TEXTS)
    }

    private fun status(packageName: String) = modules.listInstalled().single { it.candidate.packageName == packageName }.status

    private fun isOn(packageName: String) = records.find(packageName)?.isEnabled == true

    private fun offRows() = audit.filter { it.second == AuditAction.MODULE_OFF }.map { it.first to it.third }

    private fun dependentRows() = listOf(
        AuditActor.SYSTEM to "$PIN · missing-requirement",
        AuditActor.SYSTEM to "$TEXTS · missing-requirement",
    )

    private suspend fun upgradeScreen() {
        approveChain()
        packages.info[SCREEN] = packages.info.getValue(SCREEN).copy(
            requestedPermissions = listOf("android.permission.POST_NOTIFICATIONS", "android.permission.USE_BIOMETRIC"),
            updatedAtMs = 2,
        )
    }

    @Test fun screenPermissionUpgradePreservesSavedPinsAcrossRestartAndBothApprovals() = runBlocking<Unit> {
        upgradeScreen()
        val unlock = RiskyAbilityId.UNLOCK_PIN
        val switch = StoredKey.Family.RISK.toKey(unlock.key)
        val sealed = mapOf<StoredKey, String>(
            StoredKey.Fixed.UNLOCK_PIN to "sealed-lock",
            switch to "1",
        )
        val saved = sealed.toMutableMap()
        val modulePins = mutableSetOf("lock_screen", "example.app")
        var store = records
        fun restart(): InstalledModules {
            val restored = FakeModuleStore()
            store.listAll().forEach {
                restored.save(assertNotNull(StoredModule.parse(StoredModule.toStored(it), failures::add)))
            }
            store.listProviders().forEach(restored::saveProvider)
            store = restored
            return InstalledModules(
                packages, restored, { _, _, _ -> }, failures::add,
                {
                    Risks.turnOff(
                        unlock, saved[switch] == "1",
                        saveOff = { saved[switch] = "0" },
                        deleteBasePin = { saved.remove(StoredKey.Fixed.UNLOCK_PIN) != null },
                        forgetModulePin = { modulePins.remove("lock_screen") },
                    )
                }, {}, Dispatchers.Unconfined,
            )
        }
        val first = restart()
        first.rescan()
        assertEquals(sealed, saved)
        assertFalse(first.features.has(Feature.PIN_UNLOCK))
        assertNull(first.findProvider(pin))
        val next = restart()
        next.rescan()
        assertTrue(next.approve(assertNotNull(next.findApproval(SCREEN))))
        next.rescan()
        assertNull(next.findProvider(pin))
        assertFalse(next.features.has(Feature.PIN_UNLOCK))
        assertTrue(next.approve(assertNotNull(next.findApproval(PIN))))
        assertEquals(PIN, next.findProvider(pin)?.packageName)
        assertEquals(sealed, saved)
        assertEquals(setOf("lock_screen", "example.app"), modulePins)
        assertTrue(failures.isEmpty())

        assertTrue(next.turnOff(PIN))
        assertEquals("0", saved[switch])
        assertNull(saved[StoredKey.Fixed.UNLOCK_PIN])
        assertEquals(setOf("example.app"), modulePins)
    }

    @Test fun aReplacementCannotInheritUnlockWhileScreenAwaitsReview() = runBlocking<Unit> {
        upgradeScreen()
        modules.rescan()
        assertEquals(0, pinSwitchOffs)
        add(SPARE, "screen.pin/1")
        approve(SPARE)
        assertEquals(SPARE, modules.findProvider(pin)?.packageName)
        assertEquals(1, pinSwitchOffs)
    }

    @Test fun aModuleWithAMissingRequirementIsNotApproved() = runBlocking<Unit> {
        add(PIN, "screen.pin/1", "screen/1")
        modules.rescan()
        val review = assertNotNull(modules.findApproval(PIN))

        assertEquals(ModuleTurnOnRefusal.MissingProvider(setOf(screen)), modules.findTurnOnRefusal(review))
        assertFalse(modules.approve(review))

        assertNull(records.find(PIN))
        assertEquals(emptyList(), audit)
        assertEquals(emptyMap(), records.listProviders())
    }

    @Test fun aModuleTurnsOnOnceItsRequirementHasAProvider() = runBlocking<Unit> {
        add(SCREEN, "screen/1")
        add(PIN, "screen.pin/1", "screen/1")
        approve(SCREEN)
        modules.rescan()
        assertNull(modules.findTurnOnRefusal(assertNotNull(modules.findApproval(PIN))))

        approve(PIN)

        assertEquals(setOf(screen), records.find(PIN)?.requires)
        assertEquals(ModuleStatus.On, status(PIN))
        assertEquals(PIN, records.listProviders()[pin])
    }

    @Test fun turningOffAProviderTurnsOffEveryDependentDownTheChain() = runBlocking<Unit> {
        approveChain()
        assertEquals(listOf(PIN, TEXTS), modules.listDependents(SCREEN).map { it.packageName })
        assertEquals(listOf(TEXTS), modules.listDependents(PIN).map { it.packageName })
        assertEquals(emptyList(), modules.listDependents(TEXTS))

        assertTrue(modules.turnOff(SCREEN))

        assertEquals(listOf(AuditActor.OWNER to SCREEN) + dependentRows(), offRows())
        assertFalse(isOn(PIN))
        assertFalse(isOn(TEXTS))
        assertEquals(ModuleStatus.Off, status(PIN))
        assertFalse(modules.listInstalled().any { it.isApproved || it.serving.isNotEmpty() })
        assertEquals(emptyMap(), records.listProviders())
        assertFalse(modules.features.has(Feature.PIN_UNLOCK))
        assertFalse(modules.features.has(Feature.TEXT_MESSAGES))
        assertEquals(1, pinSwitchOffs)
    }

    @Test fun removingAProviderTurnsOffItsDependents() = runBlocking<Unit> {
        approveChain()

        packages.services.removeAll { it.packageName == SCREEN }
        modules.onPackageRemoved(SCREEN)

        assertEquals(listOf(AuditActor.SYSTEM to "$SCREEN · removed") + dependentRows(), offRows())
    }

    @Test fun blockingAProviderTurnsOffItsDependents() = runBlocking<Unit> {
        approveChain()

        packages.changeSigners(SCREEN, setOf(REPLACEMENT))
        modules.rescan()

        assertEquals(ApprovedModule.State.BLOCKED, records.find(SCREEN)?.state)
        assertEquals(dependentRows(), offRows())
    }

    @Test fun aProviderThatStopsServingTheInterfaceTurnsOffItsDependents() = runBlocking<Unit> {
        approveChain()

        update(SCREEN, "code/1")
        modules.rescan()

        assertTrue(isOn(SCREEN))
        assertEquals(dependentRows(), offRows())
    }

    @Test fun anotherOnModuleTakesOverAndDependentsStayOn() = runBlocking<Unit> {
        add(SCREEN, "screen/1")
        add(PIN, "screen.pin/1", "screen/1")
        add(SPARE, "screen/1")
        approve(SCREEN)
        approve(PIN)
        approve(SPARE)
        assertEquals(emptyList(), modules.listDependents(SCREEN))

        assertTrue(modules.turnOff(SCREEN))

        assertTrue(isOn(PIN))
        assertEquals(SPARE, records.listProviders()[screen])
        assertEquals(listOf(AuditActor.OWNER to SCREEN), offRows())
    }

    @Test fun nothingTurnsBackOnByItself() = runBlocking<Unit> {
        approveChain()
        modules.turnOff(SCREEN)

        approve(SCREEN)
        modules.rescan()

        assertTrue(isOn(SCREEN))
        assertFalse(isOn(PIN))
        assertFalse(isOn(TEXTS))
    }

    @Test fun anUpdateThatAddsARequirementNeedsApprovalAndKeepsTheApprovedScope() = runBlocking<Unit> {
        add(PIN, "screen.pin/1")
        approve(PIN)

        update(PIN, "screen.pin/1", "screen/1")
        modules.rescan()

        val change = assertIs<ModuleStatus.NeedsReapproval>(status(PIN)).change
        assertEquals(setOf(screen), change.newRequirements)
        assertTrue(isOn(PIN))
        assertEquals(PIN, records.listProviders()[pin])
        assertEquals(emptyList(), offRows())
        assertFalse(modules.approve(assertNotNull(modules.findApproval(PIN))))
        assertEquals(emptySet(), records.find(PIN)?.requires)
    }

    @Test fun anUpdateThatRemovesARequirementNoLongerDependsOnIt() = runBlocking<Unit> {
        add(SCREEN, "screen/1")
        add(PIN, "screen.pin/1", "screen/1")
        approve(SCREEN)
        approve(PIN)

        update(PIN, "screen.pin/1")
        modules.rescan()
        assertEquals(ModuleStatus.On, status(PIN))
        assertEquals(emptyList(), modules.listDependents(SCREEN))
        modules.turnOff(SCREEN)

        assertTrue(isOn(PIN))
        assertEquals(listOf(AuditActor.OWNER to SCREEN), offRows())
    }

    @Test fun anApprovalThatWouldMakeModulesNeedEachOtherIsRefused() = runBlocking<Unit> {
        add(SCREEN, "screen/1")
        add(PIN, "screen.pin/1", "screen/1")
        approve(SCREEN)
        approve(PIN)

        update(SCREEN, "screen/1", "screen.pin/1")
        modules.rescan()
        val review = assertNotNull(modules.findApproval(SCREEN))

        assertEquals(ModuleTurnOnRefusal.Loop, modules.findTurnOnRefusal(review))
        assertFalse(modules.approve(review))
        assertEquals(emptySet(), records.find(SCREEN)?.requires)
        assertTrue(isOn(PIN))
    }

    @Test fun aFourthModuleInAChainIsRefused() = runBlocking<Unit> {
        approveChain()
        add(SPARE, "code/1", "texts/1")
        modules.rescan()
        val review = assertNotNull(modules.findApproval(SPARE))

        assertEquals(ModuleTurnOnRefusal.ChainTooLong, modules.findTurnOnRefusal(review))
        assertFalse(modules.approve(review))
        assertNull(records.find(SPARE))
    }

    @Test fun aProviderThatLostItsOwnRequirementDoesNotSatisfyANewModule() = runBlocking<Unit> {
        add(SCREEN, "screen/1")
        add(PIN, "screen.pin/1", "screen/1")
        approve(SCREEN)
        approve(PIN)
        add(TEXTS, "texts/1", "screen.pin/1")
        modules.rescan()
        val review = assertNotNull(modules.findApproval(TEXTS))

        packages.services.removeAll { it.packageName == SCREEN }

        assertFalse(modules.approve(review))
        assertNull(records.find(TEXTS))
        assertFalse(isOn(PIN))
    }

    private companion object {
        const val SPARE = "test.module.spare"
    }
}
