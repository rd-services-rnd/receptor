package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppInputTest {
    private fun args(vararg values: String) = Args.parse(values.toList(), listOf(Opt("package", "PACKAGE", "")))
    private fun launch(args: Args) = AppInput.parseLaunch(args) {}.name.getOrThrow()
    private fun stop(args: Args) = AppInput.parseStop(args) {}.name.getOrThrow()
    private fun open(args: Args) = AppInput.parseOpen(args) {}.let { it.uri.getOrThrow() to it.packageName }

    @Test fun keepsPackageAndLinkTextWithoutNewRestrictions() {
        for (text in listOf("", "pkg/.Main", " URI with spaces ", "https://example.test/%bad")) {
            assertEquals(text, launch(args(text, "ignored")))
            assertEquals(text, stop(args(text)))
            assertEquals(text to "", open(args(text, "--package=first", "--package=")))
        }
        assertEquals("link" to null, open(args("link")))
    }

    @Test fun keepsExactMissingArgumentLabels() {
        assertEquals("missing package (see 'receptor app list')", assertFailsWith<UsageException> { launch(args()) }.message)
        assertEquals("missing package", assertFailsWith<UsageException> { stop(args()) }.message)
        assertEquals("missing URI", assertFailsWith<UsageException> { open(args()) }.message)
    }
    @Test fun `a package needs launch rather than a link handler`() {
        val error = assertFailsWith<UsageException> { open(args("com.example.photos")) }
        assertEquals("app open needs a link. To open an app, use `receptor app launch com.example.photos`.", error.message)
    }

    @Test fun `links keep their scheme and payload`() {
        for (link in listOf("geo:0,0", "https://example.org", "example+app://item", "tel:123")) assertEquals(link, open(args(link)).first)
    }
}
