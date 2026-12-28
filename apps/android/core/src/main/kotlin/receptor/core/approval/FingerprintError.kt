package receptor.core.approval

enum class FingerprintUse { OWNER_SETTING, APPROVAL }

sealed interface FingerprintFailure {
    data object Dismissed : FingerprintFailure
    data object Lockout : FingerprintFailure
    data object NoneEnrolled : FingerprintFailure
    data class Failed(val reason: String) : FingerprintFailure
}

enum class FingerprintError {
    USER_CANCELLED, CANCELLED, NEGATIVE_BUTTON, LOCKOUT, LOCKOUT_PERMANENT, NO_BIOMETRICS, OTHER;

    fun toFailure(use: FingerprintUse, text: String): FingerprintFailure = when (this) {
        USER_CANCELLED, CANCELLED, NEGATIVE_BUTTON -> FingerprintFailure.Dismissed
        LOCKOUT, LOCKOUT_PERMANENT -> FingerprintFailure.Lockout
        NO_BIOMETRICS -> FingerprintFailure.NoneEnrolled
        OTHER -> failure(use, text)
    }

    private fun failure(use: FingerprintUse, text: String) =
        FingerprintFailure.Failed(if (use == FingerprintUse.OWNER_SETTING) text.trimEnd('.') else text)
}
