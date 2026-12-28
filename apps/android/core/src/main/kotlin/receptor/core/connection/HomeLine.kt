package receptor.core.connection

import receptor.core.auth.Connection

sealed interface HomeLine {
    data object Empty : HomeLine
    data class Unused(val agents: Int) : HomeLine
    data class Used(val agents: Int, val lastUsedAtMs: Long) : HomeLine
    data class PausedAgents(val active: Int, val paused: Int) : HomeLine
    data class SignedOut(val active: Int, val signedOut: Int) : HomeLine
    data class PausedAndSignedOut(val active: Int, val paused: Int, val signedOut: Int) : HomeLine

    companion object {
        fun build(connections: List<Connection>, pausedIds: Set<String>, signedOutIds: Set<String>): HomeLine {
            if (connections.isEmpty()) return Empty
            val signedOut = connections.count { it.id in signedOutIds }
            val paused = connections.count { it.id in pausedIds && it.id !in signedOutIds }
            val active = connections.size - signedOut - paused
            return when {
                signedOut > 0 && paused > 0 -> PausedAndSignedOut(active, paused, signedOut)
                signedOut > 0 -> SignedOut(active, signedOut)
                paused > 0 -> PausedAgents(active, paused)
                else -> buildUsage(connections)
            }
        }

        private fun buildUsage(connections: List<Connection>): HomeLine {
            val lastUsedAtMs = connections.mapNotNull(Connection::findLastUsedAt).maxOrNull()
            return if (lastUsedAtMs == null) Unused(connections.size) else Used(connections.size, lastUsedAtMs)
        }
    }
}

fun Connection.findLastUsedAt(): Long? = lastUsedAt.takeIf { it > createdAt }
