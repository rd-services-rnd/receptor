package app.receptor.broker

import app.receptor.broker.notify.Notices.Notice
import app.receptor.broker.notify.findTriedNowOn
import receptor.core.prefs.NoticeKind
import kotlin.test.Test
import kotlin.test.assertEquals

class TriedNoticesTest {
    private val triedCamera = Notice("tried:camera", NoticeKind.Known.TRIED, "claude", "camera", at = 1)
    private val triedContacts = Notice("tried:contacts", NoticeKind.Known.TRIED, "chatgpt", "contacts", at = 1)
    private val missed = Notice("missed:1", NoticeKind.Known.MISSED, "claude", "camera", at = 1)

    @Test fun turningAnAbilityOnSettlesTheNoticeThatItWasOff() {
        val settled = findTriedNowOn(listOf(triedCamera, triedContacts, missed)) { agent, ability -> agent == "claude" && ability == "camera" }
        assertEquals(setOf("tried:camera"), settled)
    }

    @Test fun anAbilityOnForAnotherAgentOnlyKeepsTheNotice() {
        assertEquals(emptySet(), findTriedNowOn(listOf(triedCamera)) { agent, _ -> agent == "chatgpt" })
    }
}
