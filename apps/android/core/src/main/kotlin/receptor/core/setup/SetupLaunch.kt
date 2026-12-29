package receptor.core.setup

enum class SetupLaunch {
    OPEN_SETUP, FINISH_SETUP, KEEP_PAGE;

    companion object {
        fun decide(isRestored: Boolean, isSetupDone: Boolean, hasAgent: Boolean): SetupLaunch = when {
            isSetupDone -> KEEP_PAGE
            hasAgent -> FINISH_SETUP
            isRestored -> KEEP_PAGE
            else -> OPEN_SETUP
        }
    }
}
