package receptor.core.setup

enum class SetupPage {
    QUESTION, CHOOSE_APP, PAUSED, SIGN_IN, LINK, GIVE_ACCESS, OFFER_NOTICES, CONNECT;

    val canFinishLater: Boolean get() = this > CHOOSE_APP

    companion object {
        internal fun decide(facts: SetupFacts): SetupPage {
            val attempt = facts.attempt
            val isSigningInFirst = attempt.isSigningInFirst && facts.link != PhoneLink.READY
            return when {
                !isSigningInFirst && attempt.client == null -> if (attempt.asksForAQuestion) QUESTION else CHOOSE_APP
                facts.isPaused -> PAUSED
                facts.link == PhoneLink.SIGNED_OUT -> SIGN_IN
                facts.link == PhoneLink.WORKING -> LINK
                facts.needsAccess -> GIVE_ACCESS
                facts.areNoticesUndecided && !attempt.isReconnecting -> OFFER_NOTICES
                else -> CONNECT
            }
        }
    }
}
