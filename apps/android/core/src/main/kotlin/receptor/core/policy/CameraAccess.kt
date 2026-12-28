package receptor.core.policy

enum class CameraAccess {
    BLOCKED, ASK_EACH_TIME, FOREGROUND, THROUGH_SCREEN;

    companion object {
        fun forAgent(settings: AgentSettings?): CameraAccess = when {
            settings == null || !settings.canAct -> BLOCKED
            settings.asksEveryStep -> ASK_EACH_TIME
            RiskyAbilityId.CAMERA in settings.riskyAbilities -> THROUGH_SCREEN
            else -> FOREGROUND
        }
    }
}
