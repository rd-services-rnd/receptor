package app.receptor.broker

import app.receptor.broker.approval.ForegroundPromptQueue
import receptor.core.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ForegroundPromptQueueTest {
    private var nowMs = 1_000L
    private val queue = ForegroundPromptQueue(Clock { nowMs })

    @Test fun aPromptQueuedWhilePausedRunsAsSoonAsTheActivityResumes() {
        val events = mutableListOf<String>()
        queue.onResumed()
        assertTrue(queue.isForeground)
        queue.onPaused()
        assertFalse(queue.isForeground)

        queue.runOrQueue { events += "open" }
        assertEquals(emptyList(), events)

        nowMs += 250L
        queue.onResumed()
        assertEquals(listOf("open"), events)

        queue.onPaused()
        queue.onResumed()
        assertEquals(listOf("open"), events)
    }

    @Test fun aPromptRequestedWhileForegroundRunsImmediatelyAndDoesNotRepeatOnResume() {
        val events = mutableListOf<String>()
        queue.onResumed()

        queue.runOrQueue { events += "open" }
        assertEquals(listOf("open"), events)

        queue.onPaused()
        queue.onResumed()
        assertEquals(listOf("open"), events)
    }

    @Test fun aQueuedPromptThatExpiresBeforeResumeIsDropped() {
        val events = mutableListOf<String>()
        queue.runOrQueue { events += "open" }

        nowMs += ForegroundPromptQueue.EXPIRY_MS + 1L
        queue.onResumed()
        assertEquals(emptyList(), events)
    }

    @Test fun repeatedQueuedPromptsCoalesceToOneLaunchOnResume() {
        val events = mutableListOf<String>()
        queue.runOrQueue { events += "first" }
        queue.runOrQueue { events += "second" }
        queue.onResumed()
        assertEquals(listOf("second"), events)
    }

    @Test fun extraPausesDoNotMakeTheForegroundCountNegative() {
        queue.onPaused()
        queue.onPaused()
        assertFalse(queue.isForeground)
        queue.onResumed()
        assertTrue(queue.isForeground)
    }

    @Test fun cancellingAQueuedPromptByKeyDropsOnlyThatPrompt() {
        val events = mutableListOf<String>()
        assertFalse(queue.runOrQueue(key = "req-1") { events += "first" })
        queue.cancel("req-other")
        queue.cancel("req-1")
        queue.onResumed()
        assertEquals(emptyList(), events)
    }
}
