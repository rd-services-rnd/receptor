package receptor.conventions

data class BannedHit(val path: String, val comment: Comment, val rules: List<BannedRule>)

data class ModuleCommentReport(
    val module: String,
    val fileCount: Int,
    val sourceLineCount: Int,
    val commentLineCount: Int,
    val banned: List<BannedHit>,
) {
    val commentSharePercent: Double get() = if (sourceLineCount == 0) 0.0 else 100.0 * commentLineCount / sourceLineCount
    val isWithinBudget: Boolean get() = commentSharePercent < BUDGET_PERCENT && banned.isEmpty()

    fun toLine(): String =
        "%-14s files %4d  lines %6d  comment lines %5d  share %5.2f%%  banned %4d".format(
            module, fileCount, sourceLineCount, commentLineCount, commentSharePercent, banned.size,
        )

    companion object {
        const val BUDGET_PERCENT = 0.5
    }
}

object CommentAudit {
    private val KOTLIN_DIRECTIVE = Regex("""^//\s*(noinspection|ktlint|detekt|@formatter)""")
    private val GO_DIRECTIVE = Regex("""^//go:""")
    private val TYPESCRIPT_DIRECTIVE = Regex("""^//\s*@ts-|^///\s*<reference""")
    private val SHELL_DIRECTIVE = Regex("""^#!|^#\s*shellcheck\s""")

    fun isToolDirective(path: String, comment: Comment) = when (comment.kind) {
        Comment.Kind.LINE -> isLineDirective(path, comment.text)
        Comment.Kind.HASH -> SHELL_DIRECTIVE.containsMatchIn(comment.text) && (comment.firstLine == 1 || !comment.text.startsWith("#!"))
        Comment.Kind.BLOCK, Comment.Kind.KDOC, Comment.Kind.XML -> false
    }

    private fun isLineDirective(path: String, text: String): Boolean = when {
        path.endsWith(".kt") || path.endsWith(".kts") -> KOTLIN_DIRECTIVE.containsMatchIn(text)
        path.endsWith(".go") -> GO_DIRECTIVE.containsMatchIn(text)
        path.endsWith(".ts") -> TYPESCRIPT_DIRECTIVE.containsMatchIn(text)
        else -> false
    }

    fun listMultiLineReasonStarts(file: SourceFile): List<Int> {
        val lines = SourceComments.parse(file.path, file.text).filterNot { isToolDirective(file.path, it) }
            .flatMap { it.firstLine..it.lastLine }.toSortedSet()
        return lines.filter { it + 1 in lines && it - 1 !in lines }
    }

    fun report(module: String, files: List<SourceFile>, rules: List<BannedRule>): ModuleCommentReport {
        var sourceLines = 0
        var commentLines = 0
        val banned = mutableListOf<BannedHit>()
        for (file in files) {
            sourceLines += file.nonBlankLineCount
            val comments = SourceComments.parse(file.path, file.text)
            commentLines += comments.filterNot { isToolDirective(file.path, it) }.flatMap { it.firstLine..it.lastLine }.toSet().size
            for (comment in comments) {
                val broken = rules.filter { it.matches(comment) }
                if (broken.isNotEmpty()) banned += BannedHit(file.path, comment, broken)
            }
        }
        return ModuleCommentReport(module, files.size, sourceLines, commentLines, banned)
    }
}
