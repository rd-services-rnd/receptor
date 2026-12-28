package receptor.core.sandbox

enum class SandboxLimit(val key: String, val gigabytes: Int) {
    ONE_GB("1gb", 1),
    TWO_GB("2gb", 2),
    FIVE_GB("5gb", 5),
    ;

    val bytes: Long get() = gigabytes * BYTES_PER_GIGABYTE

    fun isFull(usage: SandboxUsage): Boolean = usage.totalBytes >= bytes

    fun isRaiseFrom(before: SandboxLimit): Boolean = bytes > before.bytes

    companion object {
        const val BYTES_PER_GIGABYTE = 1_000_000_000L
        val DEFAULT = ONE_GB

        fun find(key: String?): SandboxLimit? = entries.firstOrNull { it.key == key }
    }
}
