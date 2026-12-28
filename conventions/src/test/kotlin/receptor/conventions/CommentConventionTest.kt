package receptor.conventions

import kotlin.test.Test
import kotlin.test.fail

class CommentConventionTest {
    private val minimumFiles = mapOf(
        "core" to 25, "shell" to 6, "server" to 10, "broker" to 65, "runtime" to 8, "androidkit" to 3, "uikit" to 15, "shellkit" to 3, "sandbox" to 6, "modules:screen" to 6, "modules:pin" to 7, "modules:sms" to 6, "modules:places" to 6, "modules:shared" to 2, "conventions" to 8, SourceTree.BUILD_SCRIPTS to 6,
        SourceTree.GO_MODULE to 10, SourceTree.TYPESCRIPT_MODULE to 15, SourceTree.SHELL_SCRIPTS to 3,
    )

    private val rules: List<BannedRule> = BannedComment.entries + LocalBannedWords.read(tree.root)

    @Test fun `every module stays within the comment budget with nothing banned`() {
        val problems = mutableListOf<String>()
        for (module in SourceTree.COMMENT_SCOPES) {
            val files = tree.filesOf(module)
            requireFound("source files in $module", files.size, minimumFiles.getValue(module))
            val report = CommentAudit.report(module, files, rules)
            println(report.toLine())
            if (report.isWithinBudget) continue
            if (report.commentSharePercent >= ModuleCommentReport.BUDGET_PERCENT) {
                problems += "$module: ${"%.2f".format(report.commentSharePercent)}% comment lines, over the ${ModuleCommentReport.BUDGET_PERCENT}% budget"
            }
            report.banned.forEach { problems += "${it.path}:${it.comment.firstLine} ${it.rules.joinToString()}: ${it.rules.first().why}" }
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    @Test fun `config files keep only one-line reasons and nothing banned`() {
        val files = tree.filesOf(SourceTree.CONFIG_FILES)
        requireFound("config files", files.size, 30)
        val report = CommentAudit.report(SourceTree.CONFIG_FILES, files, rules)
        val problems = report.banned.map { "${it.path}:${it.comment.firstLine} ${it.rules.joinToString()}: ${it.rules.first().why}" } +
            files.flatMap { file -> CommentAudit.listMultiLineReasonStarts(file).map { "${file.path}:$it keeps a reason longer than one line" } }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }
}
