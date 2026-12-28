package receptor.conventions

object ThemeConstants {
    private val TYPESCRIPT_CONSTANT = Regex("^export const ([A-Z_]+) = `([^`$]*)`;$", RegexOption.MULTILINE)
    private val TYPESCRIPT_DECLARATION = Regex("^export ", RegexOption.MULTILINE)
    private val KOTLIN_CONSTANT = Regex("^ +const val ([A-Z_]+) = \"\"\"([^$\\n]*)\"\"\"$", RegexOption.MULTILINE)
    private val KOTLIN_DECLARATION = Regex("\\bva[lr] ")
    private val TOKEN = Regex("(--[a-z][a-z0-9-]*|color-scheme):([^:;]+)")

    fun parseTypeScriptConstants(text: String): Map<String, String> =
        parseConstants(text, TYPESCRIPT_CONSTANT, TYPESCRIPT_DECLARATION)

    fun parseKotlinConstants(text: String): Map<String, String> =
        parseConstants(text, KOTLIN_CONSTANT, KOTLIN_DECLARATION)

    fun parseTokens(tokens: String): Map<String, String> {
        val declarations = tokens.replace("\n", "").split(';')
        val parsed = declarations.map { declaration ->
            val match = requireNotNull(TOKEN.matchEntire(declaration)) { "Can't read the theme token \"$declaration\"" }
            match.groupValues[1] to match.groupValues[2]
        }
        require(parsed.map { it.first }.toSet().size == parsed.size) { "A theme token is declared twice in \"$tokens\"" }
        return parsed.toMap()
    }

    private fun parseConstants(text: String, constant: Regex, declaration: Regex): Map<String, String> {
        val constants = constant.findAll(text).map { it.groupValues[1] to it.groupValues[2] }.toList()
        val declared = declaration.findAll(text).count()
        require(constants.size == declared && constants.toMap().size == declared) {
            "Read ${constants.size} theme constants of $declared declared: has the file's shape changed?"
        }
        return constants.toMap()
    }
}
