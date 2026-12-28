package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class CommentAuditTest {
    private fun directives(path: String, text: String) =
        SourceComments.parse(path, text).map { CommentAudit.isToolDirective(path, it) }

    @Test fun `tool directives in each language are exempt`() {
        assertEquals(listOf(true, false), directives("a.kt", "//noinspection Foo\n// plain"))
        assertEquals(listOf(true, false), directives("a.go", "//go:build linux\n// plain"))
        assertEquals(listOf(true, true, false), directives("a.ts", "/// <reference types=\"x\" />\n// @ts-expect-error\n// plain"))
        assertEquals(listOf(true, true, false), directives("a.sh", "#!/bin/sh\n# shellcheck disable=SC2086\n# plain"))
    }

    @Test fun `a directive counts only in its own language`() {
        assertEquals(listOf(false, false), directives("a.kt", "//go:build linux\n// @ts-expect-error"))
        assertEquals(listOf(false, false), directives("a.go", "//noinspection Foo\n// @ts-expect-error"))
        assertEquals(listOf(false), directives("a.ts", "//go:build linux"))
    }

    @Test fun `a directive is outside the budget but its text is still checked for banned words`() {
        val report = CommentAudit.report("m", listOf(
            SourceFile("m/a.ts", "// @ts-expect-error TODO tidy\nexport {}\n"),
            SourceFile("m/b.kt", "//noinspection Foo see docs/architecture.md\nval x = 1\n"),
        ), BannedComment.entries)
        assertEquals(0, report.commentLineCount)
        assertEquals(listOf(BannedComment.TASK_MARKER, BannedComment.SPEC_SECTION), report.banned.map { it.rules.single() })
    }

    @Test fun `a shebang counts only on the first line`() {
        assertEquals(listOf(false, false), directives("a.sh", "x=1\n#!/bin/sh\n# plain").drop(0))
    }

    @Test fun `each language's comments count towards the budget`() {
        val report = CommentAudit.report("m", listOf(
            SourceFile("m/a.go", "package a\n// one\n"),
            SourceFile("m/b.ts", "/* two\n lines */ export {}\n"),
            SourceFile("m/c.sh", "#!/bin/sh\n# three\n"),
        ), BannedComment.entries)
        assertEquals(4, report.commentLineCount)
    }

    @Test fun `a reason longer than one line is found where it starts`() {
        val yaml = SourceFile(".github/workflows/a.yml", "# one\nx: 1\n# two\n# three\ny: 2 # four\n")
        val xml = SourceFile("a/src/main/AndroidManifest.xml", "<a>\n<!-- one -->\n<b/>\n<!-- two\n three -->\n</a>\n")
        assertEquals(listOf(3), CommentAudit.listMultiLineReasonStarts(yaml))
        assertEquals(listOf(4), CommentAudit.listMultiLineReasonStarts(xml))
    }

    @Test fun `a module is within budget only under half a percent with nothing banned`() {
        fun report(commentLines: Int, banned: Int) = ModuleCommentReport("m", 1, 1000, commentLines,
            List(banned) { BannedHit("m/a.kt", Comment(Comment.Kind.LINE, 1, 1, "// TODO"), listOf(BannedComment.TASK_MARKER)) })
        assertEquals(true, report(4, 0).isWithinBudget)
        assertEquals(false, report(5, 0).isWithinBudget)
        assertEquals(false, report(0, 1).isWithinBudget)
    }

    @Test fun `the banned list applies to every language`() {
        val localWords = LocalBannedWords.parse("zebedee\n")
        val report = CommentAudit.report("m", listOf(
            SourceFile("m/a.go", "// TODO tidy\n"),
            SourceFile("m/b.ts", "// see docs/architecture.md\n"),
            SourceFile("m/c.sh", "# Zebedee wants this\n"),
        ), BannedComment.entries + localWords)
        assertEquals(listOf(BannedComment.TASK_MARKER, BannedComment.SPEC_SECTION, localWords), report.banned.map { it.rules.single() })
    }
}
