package receptor.core.auth

sealed interface SignInAnswer {
    data object Approved : SignInAnswer
    data object WrongNumber : SignInAnswer
    data object NoValidFingerprint : SignInAnswer
    data object Declined : SignInAnswer

    companion object {
        fun decide(approved: Boolean, signed: Boolean, match: MatchNumber?, pickedNumber: String?): SignInAnswer = when {
            pickedNumber != null && match?.isAnswer(pickedNumber) != true -> WrongNumber
            !approved -> Declined
            pickedNumber == null && match != null -> WrongNumber
            !signed -> NoValidFingerprint
            else -> Approved
        }
    }
}
