package receptor.core.setup

import receptor.core.connect.ConnectStep

enum class SetupPage {
    QUESTION, CHOOSE_APP, TERMS, OTHER_WAYS, PAUSED, SIGN_IN, LINK, GIVE_ACCESS, OTHER_WAY, OFFER_NOTICES, CONNECT;

    val canFinishLater: Boolean get() = this > CHOOSE_APP

    companion object {
        internal fun decide(facts: SetupFacts): SetupPage {
            val attempt = facts.attempt
            val isSigningInFirst = attempt.isSigningInFirst && facts.link != PhoneLink.READY
            val way = attempt.otherWay
            return when {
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

        private fun decideOtherWay(way: ConnectStep, facts: SetupFacts): SetupPage = when {
            facts.needsTerms -> TERMS
            way == ConnectStep.OtherWays -> OTHER_WAYS
            facts.isPaused -> PAUSED
            facts.needsAccess -> GIVE_ACCESS
            else -> OTHER_WAY
        }
    }
}
