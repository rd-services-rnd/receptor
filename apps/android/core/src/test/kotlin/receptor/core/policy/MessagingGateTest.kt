package receptor.core.policy

import receptor.core.cli.screen.ScreenPoint
import kotlin.test.Test
import kotlin.test.assertEquals

class MessagingGateTest {
    @Test fun onlyTheAppChoiceAndStepApprovalDecideWhetherToAsk() {
        for (mode in AgentMode.entries) {
            val agent = mode.settings
            assertEquals(false, MessagingGate.shouldAsk(true, agent, true))
            assertEquals(false, MessagingGate.shouldAsk(false, agent, false))
            assertEquals(agent.canAct && !agent.asksEveryStep, MessagingGate.shouldAsk(true, agent, false))
        }
    }

    @Test fun aSwipeCountsAsATapOnlyWhileItStaysWithinTheTouchSlop() {
        val start = ScreenPoint(540, 1200)
        val slop = 24
        assertEquals(true, MessagingGate.isSwipeATap(start, start, slop))
        assertEquals(true, MessagingGate.isSwipeATap(start, ScreenPoint(541, 1200), slop))
        assertEquals(true, MessagingGate.isSwipeATap(start, ScreenPoint(540, 1176), slop))
        assertEquals(true, MessagingGate.isSwipeATap(start, ScreenPoint(556, 1216), slop))
        assertEquals(false, MessagingGate.isSwipeATap(start, ScreenPoint(558, 1216), slop))
        assertEquals(false, MessagingGate.isSwipeATap(start, ScreenPoint(540, 1175), slop))
        assertEquals(false, MessagingGate.isSwipeATap(start, ScreenPoint(540, 400), slop))
        assertEquals(false, MessagingGate.isSwipeATap(start, ScreenPoint(Int.MAX_VALUE, Int.MIN_VALUE), slop))
    }

    @Test fun anActOnTheKeyboardCountsAsAnActInTheAppInFront() {
        val keyboard = "com.example.keyboard"
        assertEquals("com.chat", MessagingGate.toActedPackage(keyboard, keyboard, "com.chat"))
        assertEquals("com.chat", MessagingGate.toActedPackage("com.chat", keyboard, "com.chat"))
        assertEquals("org.example.notes", MessagingGate.toActedPackage("org.example.notes", keyboard, "com.chat"))
        assertEquals(keyboard, MessagingGate.toActedPackage(keyboard, null, "com.chat"))
        assertEquals(keyboard, MessagingGate.toActedPackage(keyboard, keyboard, null))
    }
}
