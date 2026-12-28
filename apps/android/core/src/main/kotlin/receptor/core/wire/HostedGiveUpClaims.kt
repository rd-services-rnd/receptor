package receptor.core.wire

class HostedGiveUpClaims(
    private val findAsk: () -> HostedGiveUpAsk?,
    private val findSeenAtMs: () -> Long?,
    private val saveSeenAtMs: (Long) -> Unit,
    private val endAsk: () -> Unit,
) {
    @Synchronized
    fun claimOnce(report: HostedGiveUpReport?): HostedGiveUpDecision {
        val decision = HostedGiveUpDecision.decide(report, findAsk(), findSeenAtMs())
        when (decision) {
            HostedGiveUpDecision.Unchanged -> Unit
            is HostedGiveUpDecision.OwnerGaveUp -> endAskSeenAt(decision.atMs)
            is HostedGiveUpDecision.OwnerGiveUpFailed -> endAskSeenAt(decision.atMs)
            is HostedGiveUpDecision.GivenUpWithoutOwner -> saveSeenAtMs(decision.atMs)
            is HostedGiveUpDecision.Seen -> saveSeenAtMs(decision.atMs)
        }
        return decision
    }

    private fun endAskSeenAt(atMs: Long) {
        saveSeenAtMs(atMs)
        endAsk()
    }
}
