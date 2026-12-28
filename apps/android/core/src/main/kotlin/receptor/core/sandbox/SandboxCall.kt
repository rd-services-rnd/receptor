package receptor.core.sandbox

enum class SandboxCall(
    val code: Int,
    val key: String,
    val takesFd: Boolean,
    val repliesJson: Boolean,
    val repliesFd: Boolean,
    val takesBinder: Boolean = false,
) {
    RUN(1, "run", takesFd = true, repliesJson = false, repliesFd = false),
    VIEW(2, "view", takesFd = true, repliesJson = true, repliesFd = false),
    READ_FILE(3, "read_file", takesFd = false, repliesJson = false, repliesFd = true),
    STOP_ALL(4, "stop_all", takesFd = false, repliesJson = false, repliesFd = false),
    WIPE(5, "wipe", takesFd = false, repliesJson = false, repliesFd = false),
    USAGE(6, "usage", takesFd = false, repliesJson = true, repliesFd = false),
    WRITE_FILE(7, "write_file", takesFd = false, repliesJson = false, repliesFd = true),
    DISCARD_FILE(8, "discard_file", takesFd = true, repliesJson = false, repliesFd = false),
    EXPORT_HOME(9, "export_home", takesFd = false, repliesJson = false, repliesFd = true),
    IMPORT_HOME(10, "import_home", takesFd = true, repliesJson = false, repliesFd = false),
    EGRESS_ATTACH(11, "egress_attach", takesFd = false, repliesJson = false, repliesFd = false, takesBinder = true),
    ;

    companion object {
        fun find(code: Int): SandboxCall? = entries.firstOrNull { it.code == code }
    }
}
