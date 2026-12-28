package receptor.core.policy

sealed interface ShellStop {
    data object NoneSent : ShellStop

    data class Sent(val instance: String, val atMs: Long) : ShellStop

    companion object {
        fun build(lastInstance: String?, nowMs: Long): ShellStop = lastInstance?.let { Sent(it, nowMs) } ?: NoneSent
    }
}
