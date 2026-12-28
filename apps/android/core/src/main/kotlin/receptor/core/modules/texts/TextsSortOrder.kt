package receptor.core.modules.texts

object TextsSortOrder {
    private val term = Regex("[a-zA-Z_][a-zA-Z_0-9]*( +(?i:asc|desc))?")

    fun isValid(sortOrder: String): Boolean {
        val terms = sortOrder.split(",").map { it.trim(' ') }
        return terms.size <= TextsLimits.QUERY_MAX_COLUMNS && terms.all(term::matches)
    }
}
