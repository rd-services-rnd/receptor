package receptor.core.wire

sealed interface GrantPresenter {
    val peer: Peer

    fun admits(attached: PeerInstance): Boolean

    data class Instance(val instance: PeerInstance) : GrantPresenter {
        override val peer: Peer get() = instance.peer

        override fun admits(attached: PeerInstance): Boolean = attached == instance
    }

    data class AnyInstanceOf(override val peer: Peer, val assignmentId: String) : GrantPresenter {
        override fun admits(attached: PeerInstance): Boolean = attached.peer == peer
    }
}
