package receptor.conventions

sealed interface BannedRule {
    val why: String

    fun matches(comment: Comment): Boolean
}
