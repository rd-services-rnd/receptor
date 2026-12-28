package app.receptor.broker.modules

import receptor.core.audit.AuditAction
import receptor.core.audit.AuditActor
import receptor.core.features.Features
import receptor.core.modules.ApprovedModule
import receptor.core.modules.CertificateDigest
import receptor.core.modules.CodeSlotRules
import receptor.core.modules.ModuleAndroidAccess
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleEvaluation
import receptor.core.modules.ModuleFeatures
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleNode
import receptor.core.modules.ModuleOffReason
import receptor.core.modules.ModuleProviders
import receptor.core.modules.ModuleRequirements
import receptor.core.toHex

internal class ModuleScanEvaluator(
    private val store: ModuleStore,
    private val recordAudit: (String, AuditAction, String) -> Unit,
) {
    data class Evaluated(
        val installed: List<InstalledModule>,
        val features: Features,
        val providers: Map<ModuleInterface, String>,
        val on: List<ModuleNode>,
        val hasChangedPinProvider: Boolean,
    )

    fun listSupported(scan: ModuleDiscovery.Scan): List<ModuleNode> {
        val records = store.listAll().associateBy { it.packageName }
        val on = scan.candidates.mapNotNull { candidate ->
            val record = records[candidate.packageName]?.let { forInstallation(it, candidate.pkg.installedAtMs) }
                ?.takeIf { it.isEnabled } ?: return@mapNotNull null
            val evaluation = evaluateCandidate(candidate, record)
            if (evaluation.shouldBlock || evaluation.shouldDisable) return@mapNotNull null
            toNode(record, evaluation.effectiveInterfaces, candidate)
        }
        val unmet = ModuleRequirements.select(store.listProviders(), on).unmet
        return on.filterNot { it.packageName in unmet }
    }

    fun evaluate(scan: ModuleDiscovery.Scan, beforeEvaluation: (ModuleDiscovery.Scan) -> Map<ModuleInterface, String>): Evaluated {
        val previous = store.listProviders()
        val pin = ModuleInterface.Standard.SCREEN_PIN.version
        val previousPin = previous[pin]?.let(store::find)
        val picked = beforeEvaluation(scan)
        val records = store.listAll().associateBy { it.packageName }
        records.values.filter { it.packageName !in scan.packagesWithServices }.forEach { turnOffBySystem(it, ModuleOffReason.NOT_OFFERED) }
        val evaluations = mutableListOf<ModuleEvaluation>()
        val installed = scan.candidates.map { candidate ->
            val record = records[candidate.packageName]
            val reinstalled = record?.let { forInstallation(it, candidate.pkg.installedAtMs) }
            val evaluation = evaluateCandidate(candidate, reinstalled)
            if (record != null && reinstalled != null) {
                save(record, evaluation.withApprovalHash(reinstalled, candidate.parsed), evaluation)
            }
            evaluations += evaluation
            InstalledModule(
                candidate,
                evaluation.status,
                reinstalled?.isEnabled == true && !evaluation.shouldBlock && !evaluation.shouldDisable,
                emptySet(),
                record?.signerDigests.orEmpty(),
                findApprovedTiers(candidate, reinstalled),
                wasJustTurnedOff = evaluation.shouldDisable,
            )
        }
        val enabled = store.listAll().filter { it.isEnabled }.associateBy { it.packageName }
        val effective = evaluations.associate { it.packageName to it.effectiveInterfaces }
        val candidates = scan.candidates.associateBy { it.packageName }
        val on = enabled.values.map { toNode(it, effective[it.packageName].orEmpty(), candidates[it.packageName]) }
        val selection = ModuleRequirements.select(previous, on, picked)
        selection.unmet.forEach { turnOffBySystem(enabled.getValue(it), ModuleOffReason.MISSING_REQUIREMENT) }
        val providers = selection.providers
        val suspended = previousPin?.takeIf {
            pin !in providers && shouldKeepPinChoice(it, candidates[it.packageName], previous, evaluations, selection.unmet)
        }
        val preferences = if (suspended == null) providers else providers + (pin to suspended.packageName)
        saveProviders(previous, preferences)
        val supported = evaluations.map { if (it.packageName in selection.unmet) it.toTurnedOff() else it }
        return Evaluated(
            installed.mapIndexed { index, module ->
                module.copy(
                    status = supported[index].status,
                    isApproved = module.isApproved && module.candidate.packageName !in selection.unmet,
                    serving = supported[index].effectiveInterfaces.filterTo(linkedSetOf()) { providers[it] == module.candidate.packageName },
                    effectiveInterfaces = supported[index].effectiveInterfaces,
                    wasJustTurnedOff = module.wasJustTurnedOff || module.candidate.packageName in selection.unmet,
                )
            }.sortedWith(compareBy<InstalledModule> { it.candidate.pkg.label.lowercase() }.thenBy { it.candidate.packageName }),
            ModuleFeatures.fromEvaluations(supported, providers),
            providers,
            on.filterNot { it.packageName in selection.unmet },
            hasChangedPinProvider = previous[pin] != null && preferences[pin] != previous[pin],
        )
    }

    private fun shouldKeepPinChoice(
        record: ApprovedModule,
        candidate: ModuleCandidate?,
        previous: Map<ModuleInterface, String>,
        evaluations: List<ModuleEvaluation>,
        unmet: List<String>,
    ): Boolean {
        val screen = ModuleInterface.Standard.SCREEN.version
        val pin = ModuleInterface.Standard.SCREEN_PIN.version
        val declaration = candidate?.parsed ?: return false
        if (record.installedAtMs != candidate.pkg.installedAtMs || record.moduleId != declaration.id) return false
        if (pin !in declaration.interfaces || screen !in record.requires || screen !in declaration.requires) return false
        if (store.find(record.packageName)?.state != ApprovedModule.State.DISABLED) return false
        if (!record.isEnabled) return true
        return record.packageName in unmet && evaluations.any { it.packageName == previous[screen] && it.shouldDisable }
    }

    private fun toNode(record: ApprovedModule, serves: Set<ModuleInterface>, candidate: ModuleCandidate?): ModuleNode {
        val declared = candidate?.parsed?.requires
        val requires = if (declared == null) record.requires else record.requires intersect declared
        val code = ModuleInterface.Standard.CODE.version
        val canServeCode = record.slot == null && candidate?.parsed?.slot == null &&
            CodeSlotRules.isValidCandidate(record.packageName, null, candidate?.pkg?.hasInternet == true)
        val offered = if (canServeCode) serves else serves - code
        return ModuleNode(record.packageName, offered, requires)
    }

    private fun findApprovedTiers(candidate: ModuleCandidate, approval: ApprovedModule?): Map<ModuleInterface, ModuleAbility.Tier> {
        val declared = candidate.parsed?.abilities ?: return emptyMap()
        val approved = approval?.abilities ?: return emptyMap()
        return approved.values.mapNotNull { ability ->
            val current = declared[ability.id]?.takeIf { it.target == ability.target } ?: return@mapNotNull null
            ability.target to minOf(ability.tier, current.tier)
        }.groupingBy { it.first }.fold(ModuleAbility.Tier.READ) { tier, current -> maxOf(tier, current.second) }
    }

    fun turnOffByOwner(record: ApprovedModule) {
        if (!record.isEnabled) return
        store.save(record.withState(ApprovedModule.State.DISABLED))
        recordAudit(AuditActor.OWNER, AuditAction.MODULE_OFF, record.packageName)
    }

    fun turnOffBySystem(record: ApprovedModule, reason: ModuleOffReason) {
        if (!record.isEnabled) return
        store.save(record.withState(ApprovedModule.State.DISABLED))
        recordAudit(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(record.packageName, reason))
    }

    private fun evaluateCandidate(candidate: ModuleCandidate, record: ApprovedModule?): ModuleEvaluation {
        val signersMatch = record != null && CertificateDigest.matchesPinnedSigners(
            record.signerDigests, candidate.pkg.signerDigests,
        ) { it.toHex() in candidate.signersInAndroid }
        val access = ModuleAndroidAccess(candidate.pkg.requestedPermissions, candidate.pkg.hasInternet)
        return ModuleEvaluation.evaluate(candidate.packageName, candidate.declaration, record, signersMatch, access)
    }

    private fun save(before: ApprovedModule, reinstalled: ApprovedModule, evaluation: ModuleEvaluation) {
        when {
            evaluation.shouldBlock -> {
                store.save(reinstalled.withState(ApprovedModule.State.BLOCKED))
                if (before.isEnabled) recordAudit(AuditActor.SYSTEM, AuditAction.MODULE_BLOCKED, before.packageName)
            }
            evaluation.shouldDisable -> turnOffBySystem(reinstalled, ModuleOffReason.MORE_ANDROID_ACCESS)
            reinstalled != before -> {
                store.save(reinstalled)
                if (before.isEnabled && !reinstalled.isEnabled) {
                    recordAudit(AuditActor.SYSTEM, AuditAction.MODULE_OFF, ModuleOffReason.toDetail(before.packageName, ModuleOffReason.REINSTALLED))
                }
            }
        }
    }

    private fun forInstallation(record: ApprovedModule, installedAtMs: Long): ApprovedModule =
        if (record.isEnabled && record.installedAtMs != installedAtMs) record.withState(ApprovedModule.State.DISABLED) else record

    private fun saveProviders(previous: Map<ModuleInterface, String>, next: Map<ModuleInterface, String>) {
        next.filter { (key, packageName) -> previous[key] != packageName }.forEach { (key, packageName) -> store.saveProvider(key, packageName) }
        (previous.keys - next.keys).forEach(store::deleteProvider)
    }
}
