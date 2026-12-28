package receptor.core.gateway

import receptor.core.wire.HostedGiveUpReport

data class HostedEnrolment(val control: String, val id: String, val secret: String, val host: String)

interface HostedEnrolmentStore {
    fun load(): HostedEnrolment?
    fun save(e: HostedEnrolment?)
    fun loadGiveUp(): HostedGiveUpReport?
    fun forgetEnrolment(report: HostedGiveUpReport)
    fun saveGiveUp(report: HostedGiveUpReport)
    fun deleteGiveUp()
}
