package receptor.core.cli

enum class StdinLimit(val maxBytes: Long, private val subject: String) {
    ORDINARY(16L * BYTES_PER_MIB, "stdin"),
    UPDATE_APK(128L * BYTES_PER_MIB, "the update file"),
    ;

    val overLimitMessage: String get() = "$subject is over ${maxBytes / BYTES_PER_MIB} MB"
}

private const val BYTES_PER_MIB = 1024L * 1024L
