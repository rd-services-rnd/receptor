package receptor.core.setup

import receptor.core.connect.ConnectStep
import receptor.core.connect.SignInCollection

enum class SetupPage {
    QUESTION, CHOOSE_APP, TERMS, OTHER_WAYS, PAUSED, SIGN_IN, LINK, GIVE_ACCESS, OTHER_WAY, OFFER_NOTICES, CONNECT, FINISH, NOT_FINISHED, CONNECTED;

    val canFinishLater: Boolean get() = this > CHOOSE_APP && this != CONNECTED

    companion object {
        internal fun decide(facts: SetupFacts): SetupPage {
            val attempt = facts.attempt
            val isSigningInFirst = attempt.isSigningInFirst && facts.link != PhoneLink.READY
            val way = attempt.otherWay
            return when {
                facts.signIn != null -> decideSignedIn(facts.signIn.collection, facts)
                way != null -> decideOtherWay(way, facts)
                !isSigningInFirst && attempt.client == null -> if (attempt.asksForAQuestion) QUESTION else CHOOSE_APP
                facts.isPaused -> PAUSED
                facts.link == PhoneLink.SIGNED_OUT -> SIGN_IN
                facts.link == PhoneLink.WORKING -> LINK
                facts.needsAccess -> GIVE_ACCESS
                facts.areNoticesUndecided && !attempt.isReconnecting -> OFFER_NOTICES
                else -> CONNECT
            }
        }

        private fun decideSignedIn(collection: SignInCollection, facts: SetupFacts): SetupPage = when (collection) {
            SignInCollection.WAITING -> if (facts.isPaused) PAUSED else FINISH
            SignInCollection.MISSED -> NOT_FINISHED
            SignInCollection.COLLECTED, SignInCollection.UNREPORTED -> CONNECTED
        }

        private fun decideOtherWay(way: ConnectStep, facts: SetupFacts): SetupPage = when {
            facts.needsTerms -> TERMS
            way == ConnectStep.OtherWays -> OTHER_WAYS
            facts.isPaused -> PAUSED
            facts.needsAccess -> GIVE_ACCESS
            else -> OTHER_WAY
        }
    }
}
