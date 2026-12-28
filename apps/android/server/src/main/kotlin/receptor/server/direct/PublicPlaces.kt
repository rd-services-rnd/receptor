package receptor.server.direct

internal class PublicPlaces(private val maxStrangers: Int, private val maxAgents: Int) {
    private val strangers = LinkedHashSet<Place>()
    private val agents = HashSet<Place>()

    fun enter(closeConnection: () -> Unit): Place? {
        val place = Place(closeConnection)
        val replaced = synchronized(this) {
            val oldest = if (strangers.size < maxStrangers) null else strangers.find { it.isReplaceable } ?: return null
            oldest?.let(strangers::remove)
            strangers.add(place)
            oldest
        }
        replaced?.closeConnection?.invoke()
        return place
    }

    inner class Place(val closeConnection: () -> Unit) {
        private var isReceiving = false

        var isAgent = false
            private set

        val isReplaceable get() = isReceiving && !isAgent

        fun moveToAgents() = synchronized(this@PublicPlaces) {
            isAgent = true
            if (agents.size < maxAgents && strangers.remove(this)) agents.add(this)
        }

        fun leave() = synchronized(this@PublicPlaces) {
            strangers.remove(this)
            agents.remove(this)
        }

        suspend fun <T> receive(read: suspend () -> T): T {
            setReceiving(true)
            try {
                return read()
            } finally {
                setReceiving(false)
            }
        }

        private fun setReceiving(value: Boolean) = synchronized(this@PublicPlaces) { isReceiving = value }
    }
}
