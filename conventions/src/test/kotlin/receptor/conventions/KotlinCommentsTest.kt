package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class KotlinCommentsTest {
    private fun bodies(source: String) = KotlinComments.parse(source).map { it.body }

    @Test fun `finds line and block comments with their lines`() {
        val found = KotlinComments.parse("val a = 1 // one\n/* two\n three */\nval b = 2")
        assertEquals(listOf(Comment.Kind.LINE to (1..1), Comment.Kind.BLOCK to (2..3)), found.map { it.kind to (it.firstLine..it.lastLine) })
    }

    @Test fun `ignores comment markers inside strings`() {
        assertEquals(emptyList(), bodies("""val url = "https://example.com/a" + "/* not */" """))
    }

    @Test fun `ignores comment markers inside raw strings and templates`() {
        val source = "val s = \"\"\"// no \${\"/* no */\"} \"\"\"\nval t = \"a \${f(\"//\")} b\" // yes"
        assertEquals(listOf("yes"), bodies(source))
    }

    @Test fun `reads a slash char literal as code`() {
        assertEquals(listOf("yes"), bodies("val c = '/'\nval d = '\\''// yes"))
    }

    @Test fun `nests block comments`() {
        val found = KotlinComments.parse("/* a /* b */ c */ val x = 1 // d")
        assertEquals(listOf(Comment.Kind.BLOCK, Comment.Kind.LINE), found.map { it.kind })
    }

    @Test fun `tells KDoc from a block comment`() {
        assertEquals(listOf(Comment.Kind.KDOC, Comment.Kind.BLOCK), KotlinComments.parse("/** doc */\n/* plain */").map { it.kind })
    }

    @Test fun `strips markers from a KDoc body`() {
        assertEquals("first\nsecond", KotlinComments.parse("/**\n * first\n * second\n */").single().body)
    }

    @Test fun `reads a quote char literal inside a template as code`() {
        val raw = "val s = \"\"\" a \${'\"'} b \"\"\"\nval x = 1 // raw"
        val plain = "val t = \"\${ '\"' }\" // plain"
        assertEquals(listOf("raw"), bodies(raw))
        assertEquals(listOf("plain"), bodies(plain))
    }

    @Test fun `reads a brace char literal inside a template as code`() {
        assertEquals(listOf("after"), bodies("val s = \"\${'}'}\" // after"))
    }

    @Test fun `follows a template expression across lines in a plain string`() {
        assertEquals(listOf("after"), bodies("val s = \"\${ xs.map {\n it // inner\n } }\" // after").filter { it == "after" })
        assertEquals(3, KotlinComments.parse("val s = \"\${ xs.map {\n it\n } }\" // after").single().firstLine)
    }

    @Test fun `counts lines through multi-line raw strings`() {
        val found = KotlinComments.parse("val s = \"\"\"\none\ntwo \${x}\n\"\"\" // here")
        assertEquals(4, found.single().firstLine)
    }

    @Test fun `ends at unterminated input`() {
        assertEquals(1, KotlinComments.parse("/* open\nval s = \"x").size)
        assertEquals(emptyList(), bodies("val s = \"\"\" never closed // not a comment"))
    }

    @Test fun `code-only view blanks comments and strings but keeps code and line breaks`() {
        val source = "val a = android.os.Build // android.view\nval b = \"androidx.x\"\n/* android.y */ val c = 'a'"
        val code = KotlinComments.codeOnly(source)
        assertEquals(source.length, code.length)
        assertEquals(3, code.lines().size)
        assertEquals(listOf("android.os.Build"), Regex("""android[\w.]*""").findAll(code).map { it.value }.toList())
    }
}
