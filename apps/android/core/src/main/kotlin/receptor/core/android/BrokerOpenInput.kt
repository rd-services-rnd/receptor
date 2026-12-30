package receptor.core.android

enum class BrokerOpenInput {
    UNCHANGED, ACTIVITY, CONNECTIONS, UPDATES, ADDRESS, MODULES, HOME, FIRST_QUESTION;

    companion object {
        const val EXTRA_OPEN = "open"
        const val OPEN_ACTIVITY = "activity"
        const val OPEN_CONNECTIONS = "connections"
        const val OPEN_UPDATES = "updates"
        const val OPEN_ADDRESS = "address"
        const val OPEN_MODULES = "modules"
        const val OPEN_HOME = "home"
        const val OPEN_FIRST_QUESTION = "first_question"

        private val destinations = mapOf(
            OPEN_ACTIVITY to ACTIVITY, OPEN_CONNECTIONS to CONNECTIONS, OPEN_UPDATES to UPDATES, OPEN_ADDRESS to ADDRESS, OPEN_MODULES to MODULES,
            OPEN_HOME to HOME, OPEN_FIRST_QUESTION to FIRST_QUESTION,
        )

        fun parse(value: String?): BrokerOpenInput = destinations[value] ?: UNCHANGED
    }
}
