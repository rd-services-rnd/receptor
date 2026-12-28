package receptor.core.cli

object AgentLabel {
    fun build(caller: Caller): String = caller.clientName.filterNot(::isUnsafe).trim().ifBlank { "Agent" }

    fun isUnsafe(c: Char) = c.isISOControl() || c.category in setOf(
        CharCategory.FORMAT, CharCategory.LINE_SEPARATOR, CharCategory.PARAGRAPH_SEPARATOR,
    )
}
