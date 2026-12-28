package receptor.core.android

sealed interface BrokerServiceInput {
    data object Start : BrokerServiceInput
    data object Pause : BrokerServiceInput
    class DeleteTrigger(val id: String) : BrokerServiceInput
    class KeepAccess(val connectionId: String) : BrokerServiceInput
    class StepDown(val connectionId: String) : BrokerServiceInput

    companion object {
        const val ACTION_PAUSE = "app.receptor.broker.PAUSE"
        const val ACTION_DELETE_TRIGGER = "app.receptor.broker.DELETE_TRIGGER"
        const val ACTION_KEEP_ACCESS = "app.receptor.broker.KEEP_ACCESS"
        const val ACTION_STEP_DOWN = "app.receptor.broker.STEP_DOWN"
        const val EXTRA_ID = "id"

        fun parse(action: String?, readId: () -> String?): BrokerServiceInput = when (action) {
            ACTION_PAUSE -> Pause
            ACTION_DELETE_TRIGGER -> readId()?.let(::DeleteTrigger) ?: Start
            ACTION_KEEP_ACCESS -> readId()?.let(::KeepAccess) ?: Start
            ACTION_STEP_DOWN -> readId()?.let(::StepDown) ?: Start
            else -> Start
        }
    }
}
