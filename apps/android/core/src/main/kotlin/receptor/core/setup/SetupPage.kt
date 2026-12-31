package receptor.core.setup

enum class SetupPage {
    QUESTION, CHOOSE_APP, SIGN_IN, CONNECT;

    companion object {
        fun decide(attempt: SetupAttempt?, isSignedIn: Boolean): SetupPage = when {
            attempt?.question == null -> QUESTION
            attempt.client == null -> CHOOSE_APP
            !isSignedIn -> SIGN_IN
            else -> CONNECT
        }
    }
}
