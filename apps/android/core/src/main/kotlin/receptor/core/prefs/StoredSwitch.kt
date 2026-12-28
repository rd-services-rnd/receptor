package receptor.core.prefs

enum class StoredSwitch {
    ABSENT, ON, OFF, OTHER;

    val isOn: Boolean get() = this == ON
    val isNotOff: Boolean get() = this != OFF

    companion object {
        fun parse(stored: String?): StoredSwitch = when (stored) {
            null -> ABSENT
            "1" -> ON
            "0" -> OFF
            else -> OTHER
        }
    }
}
