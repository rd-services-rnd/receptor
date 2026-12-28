package receptor.core.sandbox

sealed interface SandboxReply {
    data object Accepted : SandboxReply

    data object FileCollision : SandboxReply

    sealed interface Refusal : SandboxReply {
        val key: String
    }

    data object Failed : Refusal {
        override val key = "failed"
    }

    data object Unavailable : Refusal {
        override val key = "unavailable"
    }

    companion object {
        fun read(call: SandboxCall, code: Int): SandboxReply = when {
            SandboxBinder.isFileCollision(call, code) -> FileCollision
            code == SandboxBinder.ACCEPTED -> Accepted
            else -> Failed
        }
    }
}
