package receptor.server.mcp

interface Busy {
    fun begin()
    fun end()

    object None : Busy {
        override fun begin() = Unit
        override fun end() = Unit
    }
}
