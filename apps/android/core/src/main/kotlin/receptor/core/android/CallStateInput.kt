package receptor.core.android

enum class CallStateInput(val label: String) {
    IDLE("idle"), RINGING("ringing"), IN_CALL("in call");

    companion object {
        fun parse(state: Int, ringing: Int, offHook: Int): CallStateInput = when (state) {
            ringing -> RINGING
            offHook -> IN_CALL
            else -> IDLE
        }
    }
}
