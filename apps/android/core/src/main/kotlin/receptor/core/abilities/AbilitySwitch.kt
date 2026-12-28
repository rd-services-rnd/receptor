package receptor.core.abilities

enum class AbilitySwitch(val key: String) {
    PHONE("phone"),
    AGENT("agent"),
    ;

    companion object {
        fun find(key: String?): AbilitySwitch? = entries.firstOrNull { it.key == key }
    }
}
