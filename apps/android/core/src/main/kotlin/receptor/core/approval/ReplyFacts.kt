package receptor.core.approval

import receptor.core.policy.Answer

data class ReplyFacts(
    val isApproved: Boolean,
    val isSigned: Boolean,
    val isAnsweredByOwner: Boolean,
    val isPauseAsked: Boolean,
    val isReceptorPaused: Boolean,
    val isAgentPaused: Boolean,
) {
    fun toAnswer(): Answer = when {
        isPauseAsked || isReceptorPaused || isAgentPaused -> Answer.PAUSED
        isApproved && isSigned -> Answer.APPROVED
        isApproved || isAnsweredByOwner -> Answer.DECLINED
        else -> Answer.NO_ANSWER
    }
}
