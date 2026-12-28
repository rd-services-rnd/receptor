package receptor.core.auth

enum class SignInOutcome(val text: String) {
    APPROVED("approved"),
    NUMBER_MISMATCH("declined (number did not match)"),
    NO_VALID_FINGERPRINT("declined (no valid fingerprint)"),
    NO_ANSWER("no answer"),
    DECLINED("declined"),
    REQUESTED("requested");

    companion object {
        fun find(text: String): SignInOutcome? = entries.firstOrNull { it.text == text }
    }
}
