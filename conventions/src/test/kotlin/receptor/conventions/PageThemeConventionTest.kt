package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class PageThemeConventionTest {
    private val serverFolder = tree.getModuleFolder(ModuleFolder.SERVER.moduleName)
    private val relay = ThemeConstants.parseTypeScriptConstants(tree.getModuleFolder(ModuleFolder.RELAY.moduleName).resolve(RELAY_THEME).readText())
    private val phone = ThemeConstants.parseKotlinConstants(serverFolder.resolve(PHONE_THEME).readText())

    private fun getRelay(name: String) = requireNotNull(relay[name]) { "$RELAY_THEME has no $name" }

    private fun getPhone(name: String) = requireNotNull(phone[name]) { "$PHONE_THEME has no $name" }

    private fun listTokenDifferences(name: String): List<String> {
        val relayTokens = ThemeConstants.parseTokens(getRelay(name))
        return ThemeConstants.parseTokens(getPhone(name))
            .filter { (token, value) -> relayTokens[token] != value }
            .map { (token, value) -> "$name $token: phone $value, relay ${relayTokens[token]}" }
    }

    private fun findMarkPath(mark: String) = requireNotNull(MARK_PATH.find(mark)) { "No path in the Receptor mark $mark" }.groupValues[1]

    @Test fun `every theme token the phone's pages declare has the relay's value`() {
        requireFound("constants in $RELAY_THEME", relay.size, 6)
        requireFound("tokens in the phone's light theme", ThemeConstants.parseTokens(getPhone(LIGHT_TOKENS)).size, 9)
        assertEquals(emptyList(), TOKEN_LISTS.flatMap(::listTokenDifferences))
    }

    @Test fun `the phone's pages declare the same theme tokens in light and dark`() {
        assertEquals(ThemeConstants.parseTokens(getPhone(LIGHT_TOKENS)).keys, ThemeConstants.parseTokens(getPhone(DARK_TOKENS)).keys)
    }

    @Test fun `every other theme constant on the phone is the relay's exactly`() {
        val others = phone.keys - TOKEN_LISTS
        requireFound("other constants in $PHONE_THEME", others.size, 3)
        assertEquals(others.associateWith(::getRelay), others.associateWith(::getPhone))
    }

    @Test fun `the phone's Receptor mark draws the relay's path`() {
        assertEquals(findMarkPath(getRelay(RECEPTOR_MARK)), findMarkPath(getPhone(RECEPTOR_MARK)))
    }

    @Test fun `no server source but the phone's theme names a colour or draws the mark`() {
        val sources = tree.kotlinFiles(ModuleFolder.SERVER.moduleName).filter { "/src/main/" in it.path }
        requireFound("server sources", sources.size, 40)
        val themePath = "${ModuleFolder.SERVER.path}/$PHONE_THEME"
        assertEquals(emptyList(), sources.filter { it.path != themePath && (COLOUR.containsMatchIn(it.text) || MARK_PATH.containsMatchIn(it.text)) }.map { it.path })
    }

    private companion object {
        const val RELAY_THEME = "src/shared/theme-tokens.ts"
        const val PHONE_THEME = "src/main/kotlin/receptor/server/http/PageTheme.kt"
        const val LIGHT_TOKENS = "LIGHT_TOKENS"
        const val DARK_TOKENS = "DARK_TOKENS"
        const val RECEPTOR_MARK = "RECEPTOR_MARK"
        val TOKEN_LISTS = setOf(LIGHT_TOKENS, DARK_TOKENS)
        val MARK_PATH = Regex("""<path [^>]*\bd="([^"]+)"""")
        val COLOUR = Regex("#[0-9A-Fa-f]{6}\\b")
    }
}
