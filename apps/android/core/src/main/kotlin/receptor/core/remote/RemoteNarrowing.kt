package receptor.core.remote

import receptor.core.audit.AuditAction

sealed interface RemoteNarrowing {
    val kind: Kind

    fun toRefText(): String = (this as? ForConnection)?.ref?.value.orEmpty()

    sealed interface ForConnection : RemoteNarrowing {
        val ref: ConnectionRef
    }

    data object Pause : RemoteNarrowing {
        override val kind get() = Kind.PAUSE
    }

    data class PauseAgent(override val ref: ConnectionRef) : ForConnection {
        override val kind get() = Kind.PAUSE_AGENT
    }

    data class RevokeConnection(override val ref: ConnectionRef) : ForConnection {
        override val kind get() = Kind.REVOKE
    }

    data class SignOut(override val ref: ConnectionRef) : ForConnection {
        override val kind get() = Kind.SIGN_OUT
    }

    data object DisconnectAll : RemoteNarrowing {
        override val kind get() = Kind.DISCONNECT_ALL
    }

    enum class Kind(val wireName: String, val auditAction: AuditAction) {
        PAUSE("pause", AuditAction.REMOTE_PAUSE),
        REVOKE("revoke", AuditAction.REMOTE_REVOKE),
        DISCONNECT_ALL("disconnect_all", AuditAction.REMOTE_DISCONNECT_ALL),
        PAUSE_AGENT("pause_agent", AuditAction.REMOTE_PAUSE_AGENT),
        SIGN_OUT("sign_out", AuditAction.SIGNIN_ENDED),
        ;

        companion object {
            fun parse(wireName: String?): Kind = requireNotNull(entries.firstOrNull { it.wireName == wireName }) { "Unknown remote narrowing kind" }
        }
    }

    companion object {
        const val NO_SUCH_CONNECTION_OUTCOME = "no such connection"

        fun parse(kind: String?, ref: String?): RemoteNarrowing = when (Kind.parse(kind)) {
            Kind.PAUSE -> Pause.also { requireNoRef(ref) }
            Kind.PAUSE_AGENT -> PauseAgent(ConnectionRef.parse(ref))
            Kind.SIGN_OUT -> SignOut(ConnectionRef.parse(ref))
            Kind.REVOKE -> RevokeConnection(ConnectionRef.parse(ref))
            Kind.DISCONNECT_ALL -> DisconnectAll.also { requireNoRef(ref) }
        }

        private fun requireNoRef(ref: String?) = require(ref.isNullOrEmpty()) { "Remote narrowing ref on a kind that takes none" }
    }
}
