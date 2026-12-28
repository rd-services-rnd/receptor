package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class BannedCommentTest {
    private fun rulesFor(line: String) = matching(KotlinComments.parse(line).single())

    private fun matching(comment: Comment) = BannedComment.entries.filter { it.matches(comment) }.toSet()

    @Test fun `flags each kind of outside pointer`() {
        assertEquals(setOf(BannedComment.DATE), rulesFor("// added 14 Nov 2026"))
        assertEquals(setOf(BannedComment.TICKET), rulesFor("// see #21"))
        assertEquals(setOf(BannedComment.SPEC_SECTION), rulesFor("// Never touch (D10)"))
        assertEquals(setOf(BannedComment.HISTORY), rulesFor("// previously this retried"))
        assertEquals(setOf(BannedComment.TASK_MARKER), rulesFor("// TODO tidy"))
        assertEquals(setOf(BannedComment.DEVICE), rulesFor("// works on host.example-tailnet.ts.net"))
        assertEquals(setOf(BannedComment.DEVICE), rulesFor("// fails on a Pixel 8"))
        assertEquals(setOf(BannedComment.CODE), rulesFor("// val x = compute()"))
        assertEquals(setOf(BannedComment.CODE), rulesFor("// Log.d(TAG, msg)"))
        assertEquals(setOf(BannedComment.SPEC_SECTION), rulesFor("// see docs/architecture.md"))
        assertEquals(setOf(BannedComment.HISTORY), rulesFor("// this was changed to retry"))
    }

    @Test fun `flags commented-out code in shell comments too`() {
        assertEquals(setOf(BannedComment.CODE), matching(ShellComments.parse("# rm(x)").single()))
        assertEquals(emptySet(), matching(ShellComments.parse("# Release hosts: retry for ten minutes").single()))
    }

    @Test fun `flags commented-out Go, TypeScript and shell code`() {
        fun go(text: String) = matching(CStyleComments.parse(text, CStyleComments.Language.GO).single())
        fun ts(text: String) = matching(CStyleComments.parse(text, CStyleComments.Language.TYPESCRIPT).single())
        fun sh(text: String) = matching(ShellComments.parse(text).single())
        listOf("// x := compute()", "// a, err := open(p)", "// func (s *Server) stop() {", "// if err != nil {")
            .forEach { assertEquals(setOf(BannedComment.CODE), go(it), it) }
        listOf("// const x = compute();", "// let n: number = 0", "// export async function main() {", "// import { a } from \"./b\";")
            .forEach { assertEquals(setOf(BannedComment.CODE), ts(it), it) }
        listOf("# x=1", "# export PATH=/opt/bin", "# if [ -f out ]; then", "# fi")
            .forEach { assertEquals(setOf(BannedComment.CODE), sh(it), it) }
    }

    @Test fun `flags a block comment only when every line is code`() {
        assertEquals(setOf(BannedComment.CODE), rulesFor("/* val x = compute()\n   send(x) */"))
        assertEquals(setOf(BannedComment.CODE), matching(CStyleComments.parse("/*\nconst x = 1;\n*/", CStyleComments.Language.TYPESCRIPT).single()))
        assertEquals(emptySet(), rulesFor("/* The socket closes when the screen is off.\n   send(x) retries */"))
    }

    @Test fun `leaves ordinary technical wording alone`() {
        listOf(
            "// setsid, used to put each command in its own process group",
            "// the socket is no longer valid after close",
            "// haptic feedback on press",
            "// background #000000 in dark mode",
            "// issue 3 of the stream",
            "// follows the MCP spec",
            "// D8 desugars this",
            "// scale (1.5)",
            "// if the screen is off (Doze)",
            "// return null when absent (no session)",
            "// 2 Separate passes",
            "// 5 Decimal places",
            "// format XXX-XXX",
            "// Skip for now",
            "// the key is name=value pairs",
            "// done when the socket closes",
            "// if the lock is held, wait",
        ).forEach { assertEquals(emptySet(), rulesFor(it), it) }
    }

    @Test fun `leaves a plain reason alone`() {
        assertEquals(emptySet(), rulesFor("// Android kills the socket when the screen is off"))
    }

    @Test fun `ignores html entities and colour hex`() {
        assertEquals(emptySet(), rulesFor("// &#39; and the accent colour"))
        assertEquals(emptySet(), rulesFor("// accent #CCFF00 and #000000"))
    }
}
