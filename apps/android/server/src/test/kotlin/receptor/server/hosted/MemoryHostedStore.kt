package receptor.server.hosted

import receptor.core.gateway.HostedEnrolment
import receptor.core.gateway.HostedEnrolmentStore
import receptor.core.wire.HostedGiveUpReport

internal class MemoryHostedStore(var saved: HostedEnrolment?) : HostedEnrolmentStore {
    var giveUp: HostedGiveUpReport? = null
    val edits = mutableListOf<String>()

    override fun load() = saved

    override fun save(e: HostedEnrolment?) {
        saved = e
        edits += "save"
    }

    override fun loadGiveUp() = giveUp

    override fun forgetEnrolment(report: HostedGiveUpReport) {
        saved = null
        giveUp = report
        edits += "forget"
    }

    override fun saveGiveUp(report: HostedGiveUpReport) {
        giveUp = report
        edits += "give-up"
    }

    override fun deleteGiveUp() {
        giveUp = null
        edits += "delete-give-up"
    }
}
