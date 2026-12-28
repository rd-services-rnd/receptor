package app.receptor.broker.modules

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import receptor.core.audit.AuditAction
import receptor.core.sandbox.CodeRuntimeCall
import receptor.core.wire.Wire
import receptor.core.audit.AuditActor
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.modules.ApprovedModule
import receptor.core.modules.CodeSlotRules
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleNode
import receptor.core.modules.ModuleOffReason
import receptor.core.modules.ModuleStatus
import receptor.core.modules.ModuleRequirements
import receptor.core.modules.ModuleTurnOnRefusal
import receptor.core.sandbox.SandboxSlot

internal class InstalledModules(
    private val packages: ModulePackages,
    private val store: ModuleStore,
    private val recordAudit: (String, AuditAction, String) -> Unit,
    private val recordFailure: (String) -> Unit,
    private val switchOffPinUnlock: (String?) -> Unit,
    private val onChanged: () -> Unit,
    private val dispatcher: CoroutineDispatcher,
) {
    private val discovery = ModuleDiscovery(packages, recordFailure)
    private val evaluator = ModuleScanEvaluator(store, recordAudit)

    private data class Snapshot(
        val installed: List<InstalledModule>,
        val features: Features,
        val providers: Map<ModuleInterface, String>,
        val on: List<ModuleNode>,
    ) {
        companion object {
            val EMPTY = Snapshot(emptyList(), Features.BASE, emptyMap(), emptyList())
        }
    }

    @Volatile
    private var snapshot = Snapshot.EMPTY

    val features: Features get() = snapshot.features

    fun listInstalled(): List<InstalledModule> = snapshot.installed

    fun findProvider(key: ModuleInterface): ModuleCandidate? =
        listInstalled().firstOrNull { key in it.serving }?.candidate

    fun findSettingsActivity(candidate: ModuleCandidate): String? {
        val declaration = candidate.parsed ?: return null
        val activity = declaration.settings.activity ?: return null
        if (!activity.startsWith(candidate.packageName + ".")) return null
        return activity.takeIf { declaration.interfaces.any { isCurrentProvider(candidate, it) } }
    }

    fun isCurrentProvider(candidate: ModuleCandidate, key: ModuleInterface): Boolean {
        val current = listInstalled().singleOrNull { it.candidate == candidate } ?: return false
        if (!current.isApproved || current.status != ModuleStatus.On || key !in current.serving) return false
        val record = store.find(candidate.packageName) ?: return false
        if (!record.isEnabled || candidate.parsed?.matchesApproval(record.declarationHash) != true) return false
        val standard = ModuleInterface.findStandard(key) ?: return false
        val endpoint = findEndpoint(standard) ?: return false
        return endpoint.pkg == candidate.pkg && endpoint.isCurrent(packages)
    }

    fun hasApproval(packageName: String): Boolean = store.hasRecord(packageName)

    fun findEndpoint(standard: ModuleInterface.Standard): ModuleEndpoint? {
        val key = standard.version
        val module = listInstalled().firstOrNull { key in it.serving && it.isApproved } ?: return null
        val service = module.candidate.services[key] ?: return null
        val tier = module.approvedTiers[key] ?: return null
        if (service.className.isBlank()) return null
        return ModuleEndpoint(standard, service, module.candidate.pkg, module.approvedSignerDigests, tier)
    }

    fun findCodeRuntime(): ModuleEndpoint? = findEndpoint(ModuleInterface.Standard.CODE)?.takeIf {
        it.pkg.packageName == Wire.FRONT_SHELL_PACKAGE && it.service.className == CodeRuntimeCall.SERVICE
    }

    fun findSlotEndpoint(slot: SandboxSlot): ModuleEndpoint? {
        val current = snapshot
        val code = ModuleInterface.Standard.CODE.version
        val runtime = current.installed.firstOrNull { code in it.serving && it.isApproved } ?: return null
        val runtimeDeclaration = runtime.candidate.parsed ?: return null
        if (runtimeDeclaration.slot != null || !runtime.candidate.hasVerifiedSigners) return null
        if (!CodeSlotRules.isValidCandidate(runtime.candidate.packageName, null, runtime.candidate.pkg.hasInternet)) return null
        val runtimeSigners = runtime.approvedSignerDigests
        if (runtimeSigners.isEmpty() || runtime.candidate.pkg.signerDigests != runtimeSigners) return null
        val tier = runtime.approvedTiers[code] ?: return null
        val claimants = current.installed.filter { module ->
            val parsed = module.candidate.parsed ?: return@filter false
            module.candidate.hasVerifiedSigners && parsed.id == runtimeDeclaration.id &&
                code in parsed.interfaces && parsed.slot == slot && module.candidate.pkg.signerDigests == runtimeSigners
        }
        val slotModule = claimants.singleOrNull() ?: return null
        if (!slotModule.isApproved || code !in slotModule.effectiveInterfaces) return null
        if (slotModule.approvedSignerDigests != runtimeSigners) return null
        if (!CodeSlotRules.isValidGroupMember(runtime.candidate.packageName, slotModule.candidate.packageName, slot, slotModule.candidate.pkg.hasInternet)) return null
        val service = slotModule.candidate.services[code] ?: return null
        if (service.className.isBlank()) return null
        return ModuleEndpoint(ModuleInterface.Standard.CODE, service, slotModule.candidate.pkg, slotModule.approvedSignerDigests, tier)
    }

    fun findApproval(packageName: String): ModuleApproval? =
        ModuleApproval.find(packageName, listInstalled().map { it.candidate })

    fun listContested(review: ModuleApproval): Map<ModuleInterface, ModuleCandidate> {
        val current = snapshot
        val reviewed = review.members.map { it.packageName }.toSet()
        return buildMap {
            for (key in review.offers.flatMapTo(linkedSetOf()) { it.interfaces }) {
                val provider = current.providers[key]?.takeIf { it !in reviewed } ?: continue
                current.installed.firstOrNull { it.candidate.packageName == provider && key in it.serving }
                    ?.let { put(key, it.candidate) }
            }
        }
    }

    fun findTurnOnRefusal(review: ModuleApproval, picks: Map<ModuleInterface, String> = emptyMap()): ModuleTurnOnRefusal? {
        val current = snapshot
        return ModuleRequirements.findTurnOnRefusal(current.providers, current.on, review.toNodes(), picks)
    }

    fun listDependents(packageName: String): List<ModuleCandidate> {
        val current = snapshot
        val leaving = store.find(packageName)?.let(::listApprovalGroup).orEmpty().mapTo(mutableSetOf()) { it.packageName }
        return ModuleRequirements.listDependents(current.providers, current.on, leaving).mapNotNull { dependent ->
            current.installed.firstOrNull { it.candidate.packageName == dependent }?.candidate
        }
    }

    suspend fun rescan() = change { scanAndEvaluate { emptyMap() } }

    suspend fun onPackageRemoved(packageName: String) = change {
        scanAndEvaluate {
            store.find(packageName)?.let { evaluator.turnOffBySystem(it, ModuleOffReason.REMOVED) }
            emptyMap()
        }
    }

    suspend fun approve(reviewed: ModuleApproval, picks: Map<ModuleInterface, String> = emptyMap()): Boolean {
        var isApproved = false
        change {
            scanAndEvaluate { scan ->
                if (ModuleApproval.find(reviewed.primary.packageName, scan.candidates) != reviewed) return@scanAndEvaluate emptyMap()
                val offered = picks.filter { (key, packageName) -> reviewed.offers.any { it.packageName == packageName && key in it.interfaces } }
                val refusal = ModuleRequirements.findTurnOnRefusal(
                    store.listProviders(), evaluator.listSupported(scan), reviewed.toNodes(), offered,
                )
                if (refusal != null) return@scanAndEvaluate emptyMap()
                for (record in reviewed.toRecords()) {
                    if (store.find(record.packageName) == record) continue
                    store.save(record)
                    recordAudit(AuditActor.OWNER, AuditAction.MODULE_ON, record.packageName)
                }
                isApproved = true
                offered
            }
        }
        return isApproved
    }

    suspend fun turnOff(packageName: String): Boolean {
        var didTurnOff = false
        change {
            scanAndEvaluate {
                val record = store.find(packageName) ?: return@scanAndEvaluate emptyMap()
                val enabled = listApprovalGroup(record)
                if (enabled.isEmpty()) return@scanAndEvaluate emptyMap()
                enabled.forEach(evaluator::turnOffByOwner)
                didTurnOff = true
                emptyMap()
            }
        }
        return didTurnOff
    }

    private fun listApprovalGroup(record: ApprovedModule): List<ApprovedModule> {
        val code = ModuleInterface.Standard.CODE.version
        if (code !in record.interfaces) return listOf(record).filter { it.isEnabled }
        return store.listAll().filter {
            it.isEnabled && it.moduleId == record.moduleId && it.signerDigests == record.signerDigests && code in it.interfaces
        }
    }

    private fun scanAndEvaluate(beforeEvaluation: (ModuleDiscovery.Scan) -> Map<ModuleInterface, String>): ModuleScanEvaluator.Evaluated? {
        val scan = discovery.findScan(store.listAll())
        if (scan == null) {
            recordFailure("Module rescan failed")
            return null
        }
        return store.transaction { evaluator.evaluate(scan, beforeEvaluation) }
    }

    private suspend fun change(work: () -> ModuleScanEvaluator.Evaluated?) = withContext(dispatcher) {
        val evaluated = work()
        val previous = snapshot
        val next = evaluated?.let { Snapshot(it.installed, it.features, it.providers, it.on) } ?: Snapshot.EMPTY
        snapshot = next
        if (evaluated?.hasChangedPinProvider == true) switchOffPinUnlock(previous.providers[ModuleInterface.Standard.SCREEN_PIN.version])
        if (previous.installed != next.installed || Feature.entries.any { previous.features.has(it) != next.features.has(it) }) {
            onChanged()
        }
    }
}
