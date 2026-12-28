package app.receptor.module.sms

internal object SmsSelection {
    private val token = Regex("""\s++|'(?:[^']|'')*+'|[a-zA-Z_][a-zA-Z_0-9]*|[0-9]+(?:\.[0-9]+)?|<=|>=|<>|!=|==|[(),?=<>+*-]""").toPattern()
    private val unsupported = setOf("select", "with", "union", "exists", "pragma", "attach", "detach", "returning")

    fun parse(selection: String?, argumentCount: Int): String? {
        if (selection == null) {
            require(argumentCount == 0)
            return null
        }
        val matcher = token.matcher(selection)
        var offset = 0
        var parameters = 0
        var depth = 0
        while (offset < selection.length) {
            require(matcher.region(offset, selection.length).lookingAt())
            val value = matcher.group()
            require(value.lowercase() !in unsupported && !selection.startsWith("--", offset))
            when (value) {
                "?" -> {
                    require(selection.getOrNull(matcher.end())?.isDigit() != true)
                    parameters++
                }
                "(" -> depth++
                ")" -> require(--depth >= 0)
            }
            offset = matcher.end()
        }
        require(selection.isNotBlank() && depth == 0 && parameters == argumentCount)
        return selection
    }
}
