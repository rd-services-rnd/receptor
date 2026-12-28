package app.receptor.broker

import app.receptor.broker.remote.HeldLinks
import app.receptor.broker.remote.Links
import receptor.core.Clock
import receptor.core.audit.AuditRateLimit
import receptor.core.files.LinkKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HeldLinksTest {
    private val pausedAgents = mutableSetOf<String>()
    private val recorded = mutableListOf<String>()
    private var nowMs = 0L
    private val heldLinks = HeldLinks(
        isAgentPaused = pausedAgents::contains,
        findAgentName = { id -> "beta".takeIf { id == AGENT } },
        recordRefusedDownloadAndPublish = recorded::add,
        refusedDownloadsToRecord = AuditRateLimit(HeldLinks.REFUSED_DOWNLOADS_RECORDED_PER_MINUTE, HeldLinks.MINUTE_MS, Clock { nowMs }),
    )
    private val link = Links.Link("token", LinkKind.Known.SHARE, "/sdcard/a.txt", null, Long.MAX_VALUE, false, false, 0, AGENT, 0)

    @Test fun aPausedAgentsLinkIsHeld() {
        pausedAgents += AGENT

        assertTrue(heldLinks.isHeld(link))
    }

    @Test fun aLinkServesAgainOnceItsAgentIsResumed() {
        pausedAgents += AGENT
        pausedAgents -= AGENT

        assertFalse(heldLinks.isHeld(link))
    }

    @Test fun anotherAgentsPauseDoesNotHoldTheLink() {
        pausedAgents += "other"

        assertFalse(heldLinks.isHeld(link))
    }

    @Test fun aRefusedDownloadRecordsTheAgentsName() {
        heldLinks.recordRefusedDownload(link)

        assertEquals(listOf("beta"), recorded)
    }

    @Test fun aBurstOfRefusedDownloadsRecordsAtMostTheLimitEachMinute() {
        repeat(100) { heldLinks.recordRefusedDownload(link) }
        assertEquals(HeldLinks.REFUSED_DOWNLOADS_RECORDED_PER_MINUTE, recorded.size)

        nowMs += HeldLinks.MINUTE_MS
        heldLinks.recordRefusedDownload(link)

        assertEquals(HeldLinks.REFUSED_DOWNLOADS_RECORDED_PER_MINUTE + 1, recorded.size)
    }

    @Test fun aRefusedDownloadOfAGoneAgentRecordsNothing() {
        heldLinks.recordRefusedDownload(link.copy(connectionId = "gone"))

        assertTrue(recorded.isEmpty())
    }

    @Test fun activityNamesThePausedAgent() {
        assertEquals("Download refused while beta was paused", StringsXml.texts.getValue("feed_download_held").format("beta"))
    }

    private companion object {
        const val AGENT = "agent"
    }
}
