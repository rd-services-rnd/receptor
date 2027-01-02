package receptor.core.policy

enum class CameraAccess {
    BLOCKED, ASK_SESSION, FOREGROUND, THROUGH_SCREEN;

    companion object {
        fun forAgent(record: AgentRecord?): CameraAccess = when {
            record == null || !record.settings.canAct -> BLOCKED
            record.view == ModeView.Named(AgentMode.AUTOPILOT) -> FOREGROUND
            record.view == ModeView.Named(AgentMode.FULL_ACCESS) -> THROUGH_SCREEN
            else -> ASK_SESSION
        }
    }
}
