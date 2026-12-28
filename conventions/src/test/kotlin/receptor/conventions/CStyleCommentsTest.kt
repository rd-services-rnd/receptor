package receptor.conventions

import receptor.conventions.CStyleComments.Language
import kotlin.test.Test
import kotlin.test.assertEquals

class CStyleCommentsTest {
    private fun go(source: String) = CStyleComments.parse(source, Language.GO).map { it.body }
    private fun ts(source: String) = CStyleComments.parse(source, Language.TYPESCRIPT).map { it.body }

    @Test fun `finds line and block comments with their lines`() {
        val found = CStyleComments.parse("x := 1 // one\n/* two\n three */\ny := 2", Language.GO)
        assertEquals(listOf(Comment.Kind.LINE to (1..1), Comment.Kind.BLOCK to (2..3)), found.map { it.kind to (it.firstLine..it.lastLine) })
    }

    @Test fun `ignores comment markers inside Go strings, runes and raw strings`() {
        assertEquals(listOf("yes"), go("u := \"https://x/*\"\nr := '/'\nraw := `// no\n/* no */`\nz := 1 // yes"))
    }

    @Test fun `ignores comment markers inside TypeScript strings and templates`() {
        assertEquals(listOf("yes"), ts("const a = 'https://x'; const b = `wss://\${host + \"//\"}/v1`; // yes"))
    }

    @Test fun `reads a TypeScript regex literal as code`() {
        assertEquals(listOf("yes"), ts("const r = /^https?:\\/\\/[^/]+/; const q = s.replace(/[/*]/g, \"\"); // yes"))
    }

    @Test fun `reads division as code, not a regex`() {
        assertEquals(listOf("half"), ts("const h = total / 2 / 3; // half"))
        assertEquals(listOf("after"), ts("const a = a_return / 2; const b = x1in / 2; // after"))
        assertEquals(listOf("after"), ts("x++ / 2; y-- / 3; // after"))
    }

    @Test fun `tells a doc block from a plain block`() {
        assertEquals(listOf(Comment.Kind.KDOC, Comment.Kind.BLOCK), CStyleComments.parse("/** doc */\n/* plain */", Language.TYPESCRIPT).map { it.kind })
    }

    @Test fun `ends at unterminated input`() {
        assertEquals(1, CStyleComments.parse("/* open\nconst s = 1", Language.TYPESCRIPT).size)
        assertEquals(emptyList(), go("s := `never closed // not a comment"))
    }
}
