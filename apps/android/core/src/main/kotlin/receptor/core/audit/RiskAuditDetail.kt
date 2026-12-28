package receptor.core.audit

import receptor.core.policy.RiskyAbilityId

sealed interface RiskAuditDetail {
    data class Known(val id: RiskyAbilityId) : RiskAuditDetail
    data object Unknown : RiskAuditDetail

    companion object {
        const val KEPT_ON_SUFFIX = " (kept on)"

        private val STORED_TITLES = mapOf(
            "Read one-time codes" to RiskyAbilityId.READ_CODES,
            "Pass codes on" to RiskyAbilityId.PASS_CODES,
            "Fill password fields" to RiskyAbilityId.PASSWORDS,
            "Tap in Settings, installers and the Play Store" to RiskyAbilityId.SETTINGS,
            "Tap on permission screens" to RiskyAbilityId.PERMISSIONS,
            "Full access to every app" to RiskyAbilityId.FULL_ACCESS,
            "Unlock with your PIN" to RiskyAbilityId.UNLOCK_PIN,
            "Read and tap Receptor's own screens" to RiskyAbilityId.SELF_SCREENS,
            "Answer its own requests" to RiskyAbilityId.SELF_APPROVE,
            "Camera" to RiskyAbilityId.CAMERA,
        )

        fun titleOf(id: RiskyAbilityId): String = STORED_TITLES.entries.single { it.value == id }.key

        fun toStoredTitle(detail: String): String = detail.removeSuffix(KEPT_ON_SUFFIX)

        fun parse(detail: String): RiskAuditDetail =
            STORED_TITLES.entries.firstOrNull { (title, _) -> isTitleOf(detail, title) }?.let { Known(it.value) } ?: Unknown

        private fun isTitleOf(detail: String, title: String): Boolean =
            detail == title || detail == title + KEPT_ON_SUFFIX
    }
}
