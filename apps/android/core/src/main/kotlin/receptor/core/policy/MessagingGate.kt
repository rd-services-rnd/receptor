package receptor.core.policy

import receptor.core.cli.screen.ScreenPoint
import kotlin.math.abs

object MessagingGate {
    fun shouldAsk(isMessagingAct: Boolean, agent: AgentSettings, canActWithoutAsking: Boolean): Boolean =
        isMessagingAct && agent.canAct && !agent.asksEveryStep && !canActWithoutAsking

    fun isSwipeATap(start: ScreenPoint, end: ScreenPoint, touchSlopPx: Int): Boolean {
        val dx = abs(end.x.toLong() - start.x)
        val dy = abs(end.y.toLong() - start.y)
        if (dx > touchSlopPx || dy > touchSlopPx) return false
        return dx * dx + dy * dy <= touchSlopPx.toLong() * touchSlopPx
    }

    fun toActedPackage(packageAtPoint: String, keyboardPackage: String?, frontPackage: String?): String =
        if (packageAtPoint == keyboardPackage && frontPackage != null) frontPackage else packageAtPoint
}
