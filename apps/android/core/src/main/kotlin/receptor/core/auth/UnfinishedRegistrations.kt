package receptor.core.auth

object UnfinishedRegistrations {
    const val TTL_MS = 60 * 60_000L
    const val MAX_KEPT = 20

    fun listToDelete(clients: List<OAuthClient>, inUseClientIds: Set<String>, now: Long): List<OAuthClient> {
        val unfinished = clients
            .filter { it.registration == Registration.UNFINISHED && it.clientId !in inUseClientIds }
            .sortedBy { it.createdAt }
        val (expired, live) = unfinished.partition { now - it.createdAt >= TTL_MS }
        return expired + live.take((live.size - MAX_KEPT + 1).coerceAtLeast(0))
    }
}
