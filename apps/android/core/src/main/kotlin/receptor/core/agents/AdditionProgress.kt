package receptor.core.agents

import receptor.core.connect.SetupEnding

sealed interface AdditionProgress {
    val hasRoom: Boolean get() = this != Failed(Problem.FULL)

    data object Idle : AdditionProgress
    data object Working : AdditionProgress
    data class Failed(val problem: Problem) : AdditionProgress
    data class Ended(val ending: SetupEnding) : AdditionProgress

    enum class Problem {
        CHOOSE_AGAIN,
        EXPIRED,
        FULL,
        UPDATE_NEEDED,
        NOT_REACHED;

        companion object {
            fun find(reply: AgentPhonesReply<*>): Problem = when (reply) {
                is AgentPhonesReply.Refused -> when (reply.reason) {
                    AgentPhonesRefusal.EXPIRED -> EXPIRED
                    AgentPhonesRefusal.FULL -> FULL
                    AgentPhonesRefusal.UPDATE_NEEDED -> UPDATE_NEEDED
                    AgentPhonesRefusal.OFFLINE, AgentPhonesRefusal.TRY_LATER -> NOT_REACHED
                    else -> CHOOSE_AGAIN
                }
                else -> NOT_REACHED
            }
        }
    }
}
