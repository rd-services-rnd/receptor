package receptor.core.modules.texts

object TextsSelection {
    private val hiddenFromFilters = setOf("subject", "body", "snippet")
    private val columns = (TextsColumns.messages + TextsColumns.conversations).toSet() - hiddenFromFilters
    private val keywords = setOf("and", "or", "not", "in", "is", "null", "like", "between", "escape")
    private val literal = Regex("'[^']*'")
    private val word = Regex("\\w+")
    private val operators = Regex("[\\s?=<>!(),.+*/%|&~-]*")

    fun avoidsMessageText(selection: String): Boolean {
        val withoutLiterals = literal.replace(selection, " ")
        return word.findAll(withoutLiterals).all { isAllowed(it.value.lowercase()) } && operators.matches(word.replace(withoutLiterals, " "))
    }

    fun ordersByMessageText(sortOrder: String): Boolean = word.findAll(sortOrder).any { it.value.lowercase() in hiddenFromFilters }

    private fun isAllowed(word: String): Boolean = word in columns || word in keywords || word.all { it in '0'..'9' }
}
