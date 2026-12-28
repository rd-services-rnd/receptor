package receptor.core.doctor

enum class ChildProcessLimit {
    LIMITED,
    OFF,
    UNKNOWN,
    ;

    companion object {
        const val MAX_PROCESSES = 32
    }
}
