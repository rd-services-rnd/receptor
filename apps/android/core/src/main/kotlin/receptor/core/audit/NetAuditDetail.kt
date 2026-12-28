package receptor.core.audit

import kotlinx.serialization.Serializable
import receptor.core.ReceptorJson
import receptor.core.net.EgressBlockReason
import receptor.core.net.SitePattern

@Serializable
data class NetReachedHost(val host: String, val up: Long, val down: Long)

@Serializable
data class NetReachedDetail(
    val hosts: List<NetReachedHost>,
    val more: Int = 0,
    val cmd: String? = null,
) {
    fun toJson(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        const val MAX_HOSTS = 20

        fun build(hosts: List<NetReachedHost>, extraMore: Int = 0, cmd: String? = null): NetReachedDetail {
            val total = (hosts.size.toLong() + extraMore.coerceAtLeast(0)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            val command = cmd?.take(MAX_CMD_CHARS)?.ifBlank { null }
            return (minOf(hosts.size, MAX_HOSTS) downTo 0).firstNotNullOf { count ->
                val detail = NetReachedDetail(hosts.take(count), total - count, command)
                detail.takeIf { it.toJson().length <= AuditLog.MAX_DETAIL }
            }
        }

        fun parse(raw: String, recordFailure: (String) -> Unit): NetReachedDetail? =
            runCatching { ReceptorJson.decodeFromString(serializer(), raw) }
                .onFailure { recordFailure("Invalid net.reached audit detail") }
                .getOrNull()
                ?.takeIf { it.hosts.isNotEmpty() || it.more > 0 }

        private const val MAX_CMD_CHARS = 200
    }
}

@Serializable
data class NetBlockedDetail(
    val host: String,
    val port: Int,
    val reason: String,
    val tries: Int = 1,
    val cmd: String? = null,
) {
    val parsedReason: EgressBlockReason? get() = EgressBlockReason.find(reason)

    val suggestedPattern: SitePattern? get() = SitePattern.forTarget(host, port)

    fun toJson(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        fun build(host: String, port: Int, reason: EgressBlockReason, tries: Int = 1, cmd: String? = null): NetBlockedDetail =
            NetBlockedDetail(host, port, reason.key, tries.coerceAtLeast(1), cmd?.take(MAX_CMD_CHARS)?.ifBlank { null })

        fun parse(raw: String, recordFailure: (String) -> Unit): NetBlockedDetail? =
            runCatching { ReceptorJson.decodeFromString(serializer(), raw) }
                .onFailure { recordFailure("Invalid net.blocked audit detail") }
                .getOrNull()
                ?.takeIf { it.host.isNotBlank() && it.port in SitePattern.MIN_PORT..SitePattern.MAX_PORT }

        private const val MAX_CMD_CHARS = 200
    }
}

data class BoundedNetReport(
    val blocked: List<NetBlockedDetail>,
    val reached: List<NetReachedDetail>,
) {
    companion object {
        fun build(
            blocked: List<NetBlockedDetail>,
            reached: List<NetReachedHost>,
            reachedMore: Int = 0,
            cmd: String? = null,
        ): BoundedNetReport {
            val named = mutableListOf<NetReachedDetail>()
            var unnamed = reachedMore.coerceAtLeast(0)
            var left = reached
            while (left.isNotEmpty()) {
                val detail = NetReachedDetail.build(left.take(NetReachedDetail.MAX_HOSTS), cmd = cmd)
                if (detail.hosts.isEmpty()) unnamed++ else named += detail.copy(more = 0)
                left = left.drop(detail.hosts.size.coerceAtLeast(1))
            }
            val counted = if (unnamed > 0) listOf(NetReachedDetail.build(emptyList(), unnamed, cmd)) else emptyList()
            return BoundedNetReport(blocked.take(NetReachedDetail.MAX_HOSTS), named + counted)
        }
    }
}
