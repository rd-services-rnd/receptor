package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class DependencyPinningTest {
    private fun catalogue() = tree.toGradleRootFile("gradle/libs.versions.toml").readText()

    private fun section(text: String, name: String) = text.substringAfter("[$name]", "").substringBefore("\n[")

    @Test fun `version catalogue pins exact versions`() {
        val lines = section(catalogue(), "versions").lines().filter { it.isNotBlank() && !it.trim().startsWith("#") }
        requireFound("catalogue versions", lines.size, 9)
        assertEquals(emptyList(), ExactVersion.listLooseCatalogueLines(section(catalogue(), "versions")))
    }

    @Test fun `catalogue libraries and plugins take versions only by reference`() {
        val inline = Regex("""\bversion\s*=\s*"([^"]+)"""")
        val entries = listOf("libraries", "plugins").flatMap { section(catalogue(), it).lines() }
        assertEquals(emptyList(), entries.filter { inline.containsMatchIn(it) })
    }

    @Test fun `build scripts declare no inline or dynamic versions`() {
        val scripts = tree.buildScripts()
        requireFound("build scripts", scripts.size, 6)
        assertEquals(emptyList(), scripts.flatMap { s -> ExactVersion.listInlineBuildScriptVersions(s.text).map { "${s.path}: $it" } })
    }

    @Test fun `a version is exact only with major, minor and patch`() {
        listOf("4.1.0", "2.4.21", "5.20261112.1", "2026.09.00", "1.0.0-rc1", "1.2.3.4").forEach { assertEquals(true, ExactVersion.isExact(it), it) }
        listOf("4", "4.1", "^4.1.0", "~4.1.0", "4.x", "4.1.+", "latest", "1.0.0-SNAPSHOT", ">=1.0.0").forEach { assertEquals(false, ExactVersion.isExact(it), it) }
    }

    @Test fun `a catalogue version line with a trailing comment or a table value is loose`() {
        val section = "\n# a comment line\nok = \"1.2.3\"\ncommented = \"1.2.3\" # why\ntable = { strictly = \"1.2.3\" }\nshort = \"1.2\"\n"
        assertEquals(listOf("commented = \"1.2.3\" # why", "table = { strictly = \"1.2.3\" }", "short = \"1.2\""), ExactVersion.listLooseCatalogueLines(section))
    }

    @Test fun `build scripts may not name a plugin or library version inline`() {
        assertEquals(1, ExactVersion.listInlineBuildScriptVersions("""plugins { kotlin("jvm") version "2.+" }""").size)
        assertEquals(1, ExactVersion.listInlineBuildScriptVersions("""plugins { id("a.b") version "1.0.0" }""").size)
        assertEquals(1, ExactVersion.listInlineBuildScriptVersions("""implementation("a.b:c:1.+")""").size)
        assertEquals(0, ExactVersion.listInlineBuildScriptVersions("""plugins { alias(libs.plugins.kotlin.jvm) }; implementation(libs.ktor.core)""").size)
    }

    @Test fun `every package manifest pins exact versions in every dependency block`() {
        val manifests = tree.packageManifests()
        requireFound("package manifests", manifests.size, 2)
        val versions = manifests.flatMap { manifest -> listPackageVersions(manifest.text).map { (name, version) -> "${manifest.path}: $name" to version } }
        requireFound("npm packages", versions.size, 5)
        assertEquals(emptyList(), versions.filterNot { ExactVersion.isExact(it.second) })
    }

    private fun listPackageVersions(manifest: String): List<Pair<String, String>> =
        Regex(""""\w*[dD]ependencies"\s*:\s*\{([^}]*)\}""").findAll(manifest)
            .flatMap { block -> Regex(""""(@?[\w./-]+)"\s*:\s*"([^"]+)"""").findAll(block.groupValues[1]) }
            .map { it.groupValues[1] to it.groupValues[2] }
            .toList()

    @Test fun `CLI Go modules require exact versions`() {
        val goMod = tree.getModuleFolder(SourceTree.GO_MODULE).resolve("go.mod").readText()
        val requires = Regex("""^\s*(?:require\s+)?([\w.\-/]+\.[\w.\-/]+)\s+(\S+)""", RegexOption.MULTILINE).findAll(goMod)
            .map { it.groupValues[1] to it.groupValues[2] }.filterNot { it.first.startsWith("receptor.app/") }.toList()
        val exact = Regex("""^v\d+\.\d+\.\d+([-+][\w.-]+)?$""")
        assertEquals(emptyList(), requires.filterNot { exact.matches(it.second) })
    }
}
