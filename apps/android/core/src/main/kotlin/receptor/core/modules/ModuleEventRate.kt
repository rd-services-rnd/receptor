package receptor.core.modules

class ModuleEventRate {
    private val sentAt = ArrayDeque<Long>(ModuleProtocol.EVENT_MAX_PER_SECOND)

    @Synchronized
    fun take(nowMs: Long): Boolean {
        while (sentAt.isNotEmpty() && nowMs - sentAt.first() >= SECOND_MS) sentAt.removeFirst()
        if (sentAt.size == ModuleProtocol.EVENT_MAX_PER_SECOND) return false
        sentAt.addLast(nowMs)
        return true
    }

    companion object {
        private const val SECOND_MS = 1_000L
    }
}
