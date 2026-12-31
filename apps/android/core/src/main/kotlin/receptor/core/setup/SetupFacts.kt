package receptor.core.setup

data class SetupFacts(
    val attempt: SetupAttempt,
    val link: PhoneLink,
    val needsTerms: Boolean = false,
    val isPaused: Boolean = false,
    val needsAccess: Boolean = false,
    val areNoticesUndecided: Boolean = false,
    val signIn: SetupSignIn? = null,
) {
    val page: SetupPage get() = SetupPage.decide(this)

    val isSignedIn: Boolean get() = link == PhoneLink.READY

    val isAwaitingSignIn: Boolean get() = signIn == null && (page == SetupPage.CONNECT || page == SetupPage.OTHER_WAY)

    val canFinishLater: Boolean get() = page.canFinishLater && !attempt.isReconnecting

    val stops: List<SetupFacts> get() = if (signIn == null) shownChoices().let { shown -> List(shown.size) { keeping(shown.take(it)) }.drop(firstStop) + this } else listOf(this)

    private val firstStop: Int get() = if (attempt.isReconnecting) 1 else 0

    fun goBack(): SetupAttempt? = stops.dropLast(1).lastOrNull()?.attempt

    private fun shownChoices(): List<SetupChoice> = attempt.choices.filterNot {
        it == SetupChoice.SignInFirst && isSignedIn || it.changesOnlyTheSteps && page != SetupPage.CONNECT
    }

    private fun keeping(choices: List<SetupChoice>) = copy(attempt = attempt.copy(choices = choices))
}

enum class PhoneLink {
    SIGNED_OUT, WORKING, READY;

    companion object {
        fun decide(hasAcceptedTerms: Boolean, isConfirming: Boolean, hasAddress: Boolean, isSignInOffered: Boolean): PhoneLink = when {
            !hasAcceptedTerms -> SIGNED_OUT
            isConfirming -> WORKING
            hasAddress -> READY
            isSignInOffered -> SIGNED_OUT
            else -> WORKING
        }
    }
}
