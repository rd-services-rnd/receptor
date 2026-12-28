package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ThemeConstantsTest {
    @Test fun `reads TypeScript template literal exports, one of them across lines`() {
        val text = "export const LIGHT_TOKENS = `--bg:#F0F0F0;\n--text:#1B1B1B`;\nexport const FACE = `\"Google Sans\",serif`;\n"
        assertEquals(
            mapOf("LIGHT_TOKENS" to "--bg:#F0F0F0;\n--text:#1B1B1B", "FACE" to "\"Google Sans\",serif"),
            ThemeConstants.parseTypeScriptConstants(text),
        )
    }

    @Test fun `refuses a TypeScript file with an export it can't read`() {
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseTypeScriptConstants("export const FACE = `\${BASE},serif`;\n") }
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseTypeScriptConstants("export const FACE = \"serif\";\n") }
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseTypeScriptConstants("export const FACE = `serif`;\nexport function face() {}\n") }
    }

    @Test fun `reads Kotlin one-line raw string constants`() {
        val text = "object PageTheme {\n    const val FACE = \"\"\"\"Google Sans\",serif\"\"\"\n}\n"
        assertEquals(mapOf("FACE" to "\"Google Sans\",serif"), ThemeConstants.parseKotlinConstants(text))
    }

    @Test fun `refuses a Kotlin file with a constant it can't read`() {
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseKotlinConstants("    const val FACE = \"serif\"\n") }
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseKotlinConstants("    const val FACE = \"\"\"\$BASE,serif\"\"\"\n") }
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseKotlinConstants("    const val FACE = \"\"\"serif\"\"\"\n    val MONO = FACE\n") }
    }

    @Test fun `reads theme tokens and their colour scheme`() {
        assertEquals(
            mapOf("--bg" to "#1B1B1B", "--on-ink" to "#1B1B1B", "color-scheme" to "dark"),
            ThemeConstants.parseTokens("--bg:#1B1B1B;\n--on-ink:#1B1B1B;color-scheme:dark"),
        )
    }

    @Test fun `refuses theme tokens it can't read or that are declared twice`() {
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseTokens("--bg:#1B1B1B;") }
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseTokens("background:#1B1B1B") }
        assertFailsWith<IllegalArgumentException> { ThemeConstants.parseTokens("--bg:#1B1B1B;--bg:#F0F0F0") }
    }
}
