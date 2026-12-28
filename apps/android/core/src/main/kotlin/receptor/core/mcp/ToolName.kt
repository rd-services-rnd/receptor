package receptor.core.mcp

enum class ToolName(val key: String) {
    EXEC("exec"),
    VIEW("view"),
    ;

    companion object {
        fun find(key: String): ToolName? = entries.firstOrNull { it.key == key }
    }
}
