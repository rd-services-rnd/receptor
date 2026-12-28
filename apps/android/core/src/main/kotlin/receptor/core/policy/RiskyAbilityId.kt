package receptor.core.policy

import receptor.core.features.Feature

enum class RiskyAbilityId(val key: String, val level: RiskLevel, val deletesSavedPinWhenOff: Boolean = false, val feature: Feature? = null) {
    READ_CODES("read_codes", RiskLevel.HIGH),
    PASS_CODES("pass_codes", RiskLevel.HIGH),
    PASSWORDS("passwords", RiskLevel.HIGH, feature = Feature.SCREEN_CONTROL),
    SETTINGS("settings", RiskLevel.SEVERE, feature = Feature.SCREEN_CONTROL),
    PERMISSIONS("permissions", RiskLevel.SEVERE, feature = Feature.SCREEN_CONTROL),
    FULL_ACCESS("full_access", RiskLevel.HIGHEST),
    UNLOCK_PIN("unlock_pin", RiskLevel.HIGHEST, deletesSavedPinWhenOff = true, feature = Feature.PIN_UNLOCK),
    SELF_SCREENS("self_screens", RiskLevel.HIGHEST, feature = Feature.SCREEN_CONTROL),
    SELF_APPROVE("self_approve", RiskLevel.HIGHEST, feature = Feature.SCREEN_CONTROL),
    CAMERA("camera", RiskLevel.HIGHEST),
    ;

    companion object {
        fun find(key: String): RiskyAbilityId? = entries.firstOrNull { it.key == key }
    }
}
