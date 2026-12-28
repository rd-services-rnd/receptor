package receptor.core.modules

sealed interface DeclarationResult {
    data class Valid(val declaration: ModuleDeclaration) : DeclarationResult

    data class Invalid(
        val field: ModuleDeclarationFailure.Field,
        val reason: ModuleDeclarationFailure.Reason,
    ) : DeclarationResult
}

sealed interface ModuleStatus {
    data object Off : ModuleStatus

    data object On : ModuleStatus

    data object Blocked : ModuleStatus

    data class NeedsReapproval(val change: ModuleChange) : ModuleStatus

    data class Invalid(
        val field: ModuleDeclarationFailure.Field,
        val reason: ModuleDeclarationFailure.Reason,
    ) : ModuleStatus
}

data class ModuleEvaluation(
    val packageName: String,
    val status: ModuleStatus,
    val shouldBlock: Boolean,
    val effectiveInterfaces: Set<ModuleInterface>,
    val shouldDisable: Boolean = false,
) {
    fun withApprovalHash(record: ApprovedModule, declaration: ModuleDeclaration?): ApprovedModule {
        if (status != ModuleStatus.On || declaration?.hash != record.declarationHash) return record
        return record.copy(declarationHash = declaration.approvalHash)
    }

    fun toTurnedOff(): ModuleEvaluation =
        copy(status = if (status == ModuleStatus.On) ModuleStatus.Off else status, effectiveInterfaces = emptySet())

    companion object {
        fun evaluate(
            packageName: String,
            declaration: DeclarationResult,
            approved: ApprovedModule?,
            signersMatch: Boolean,
            access: ModuleAndroidAccess = ModuleAndroidAccess.NONE,
        ): ModuleEvaluation {
            if (approved != null && (approved.state == ApprovedModule.State.BLOCKED || !signersMatch)) {
                return ModuleEvaluation(
                    packageName, ModuleStatus.Blocked, approved.state != ApprovedModule.State.BLOCKED, emptySet(),
                )
            }
            if (declaration is DeclarationResult.Invalid) {
                return ModuleEvaluation(
                    packageName = packageName,
                    status = ModuleStatus.Invalid(declaration.field, declaration.reason),
                    shouldBlock = false,
                    effectiveInterfaces = emptySet(),
                )
            }
            val parsed = (declaration as DeclarationResult.Valid).declaration
            if (approved == null) {
                return ModuleEvaluation(packageName, ModuleStatus.Off, shouldBlock = false, effectiveInterfaces = emptySet())
            }
            val change = ModuleChange.compare(approved, parsed, access)
            if (!approved.isEnabled) {
                val status = if (change.needsApproval) ModuleStatus.NeedsReapproval(change) else ModuleStatus.Off
                return ModuleEvaluation(packageName, status, shouldBlock = false, effectiveInterfaces = emptySet())
            }
            if (change.hasMoreAndroidAccess) {
                return ModuleEvaluation(
                    packageName, ModuleStatus.NeedsReapproval(change), shouldBlock = false,
                    effectiveInterfaces = emptySet(), shouldDisable = true,
                )
            }
            if (change.hasChangedId || change.hasChangedSlot) {
                return ModuleEvaluation(
                    packageName = packageName,
                    status = ModuleStatus.NeedsReapproval(change),
                    shouldBlock = false,
                    effectiveInterfaces = emptySet(),
                )
            }
            val effective = approved.interfaces intersect parsed.interfaces
            val status = if (change.needsApproval) ModuleStatus.NeedsReapproval(change) else ModuleStatus.On
            return ModuleEvaluation(
                packageName = packageName,
                status = status,
                shouldBlock = false,
                effectiveInterfaces = effective,
            )
        }
    }
}
