package receptor.conventions

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PublishReleaseScriptTest {
    private val github = createTempDirectory("publish-release").toFile()
    private val created = github.resolve("created")
    private val fakes = tree.root.resolve("conventions/src/test/resources/publish-release")
    private val certificate = tree.root.resolve(".github/workflows/build.yml").readLines()
        .first { "RELEASE_CERT_SHA256: " in it }.substringAfter(": ")

    @AfterTest fun deleteFolder() {
        github.deleteRecursively()
    }

    @Test fun `a build becomes a draft with every app under the name the install page links to`() {
        createBuild()

        val result = publish(VERSION)

        assertEquals(0, result.exitCode, result.output)
        assertEquals(PUBLISHED.keys + SOURCE + SUMS, created.list().orEmpty().toSet())
        PUBLISHED.forEach { (published, built) -> assertEquals(built, created.resolve(published).readLines().last(), published) }
        assertEquals("source", created.resolve(SOURCE).readText())
    }

    @Test fun `the draft is made from the build's exact commit and the script only prints how to publish it`() {
        createBuild()

        val result = publish(VERSION)

        val arguments = listOf("v$VERSION", "--repo", REPOSITORY, "--draft", "--target", COMMIT, "--title", "Receptor $VERSION", "--notes-file")
        assertEquals(arguments, github.resolve("create-arguments").readLines(), result.output)
        assertEquals("gh release edit v$VERSION --repo $REPOSITORY --draft=false --latest", result.output.trim().lines().last())
    }

    @Test fun `the checksum list covers every other file`() {
        createBuild()

        publish(VERSION)

        val expected = (PUBLISHED.keys + SOURCE).associateWith { sha256(created.resolve(it)) }
        assertEquals(expected, created.resolve(SUMS).readLines().associate { it.substringAfter("  ") to it.substringBefore("  ") })
    }

    @Test fun `the source archive comes from the run that made the version, not another run of the same commit`() {
        createBuild()

        publish(VERSION)

        assertEquals("22", github.resolve("source-run").readText().trim())
    }

    @Test fun `an app signed with another key is refused`() {
        createBuild(certificates = mapOf("pin-release.apk" to "0".repeat(64)))

        assertRefused("receptor-pin-unlock.apk has an unexpected signing certificate")
    }

    @Test fun `an app with another version is refused`() {
        createBuild(versions = mapOf("sandbox-apks/sandbox-online3.apk" to "0.3.100006"))

        assertRefused("sandbox-online3.apk isn't version $VERSION")
    }

    @Test fun `a build with an app missing is refused`() {
        createBuild(missing = "sms-release.apk")

        assertRefused("build-$VERSION has no sms-release.apk")
    }

    @Test fun `a build without its source archive is refused`() {
        createBuild()
        github.resolve("source/$SOURCE").delete()

        assertRefused("archive is missing or has expired")
    }

    @Test fun `a build that main didn't make is refused`() {
        createBuild()
        github.resolve("runs.json").writeText("[]")

        assertRefused("no build of main made version $VERSION")
    }

    @Test fun `a version that already has a release is refused`() {
        createBuild()
        github.resolve("releases/v$VERSION").writeText("{}")

        assertRefused("there is already a release v$VERSION")
    }

    @Test fun `an error while looking for an existing release stops the script`() {
        createBuild()
        github.resolve("errors").mkdirs()
        github.resolve("errors/v$VERSION").writeText("error connecting to api.github.com")

        assertRefused("couldn't check for a release v$VERSION: error connecting to api.github.com")
    }

    @Test fun `a version that isn't three numbers is refused`() {
        createBuild()

        assertRefused("the version must be three numbers", version = "v$VERSION")
    }

    private fun assertRefused(reason: String, version: String = VERSION) {
        val result = publish(version)
        assertNotEquals(0, result.exitCode)
        assertTrue(reason in result.output, result.output)
        assertFalse(created.exists())
    }

    private fun createBuild(
        certificates: Map<String, String> = emptyMap(),
        versions: Map<String, String> = emptyMap(),
        missing: String? = null,
    ) {
        github.resolve("releases").mkdirs()
        github.resolve("releases/build-$VERSION").writeText("""{"targetCommitish":"$COMMIT"}""")
        github.resolve("runs.json").writeText("""[{"databaseId":33,"number":8},{"databaseId":22,"number":7}]""")
        github.resolve("source").mkdirs()
        github.resolve("source/$SOURCE").writeText("source")
        ZipOutputStream(github.resolve("receptor-apks.zip").outputStream()).use { zip ->
            (PUBLISHED.values + "places-release.apk" - setOfNotNull(missing)).forEach { built ->
                zip.putNextEntry(ZipEntry(built))
                zip.write("${certificates[built] ?: certificate}\n${versions[built] ?: VERSION}\n$built".toByteArray())
            }
        }
    }

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    private fun publish(version: String): Result {
        val process = ProcessBuilder("tools/publish-release.sh", version).directory(tree.root).redirectErrorStream(true).apply {
            environment()["PATH"] = "${fakes.path}:${System.getenv("PATH")}"
            environment()["JAVA_HOME"] = System.getProperty("java.home")
            environment()["BUILD_TOOLS"] = fakes.path
            environment()["FAKE_GITHUB"] = github.path
        }.start()
        val output = process.inputStream.bufferedReader().readText()
        return Result(process.waitFor(), output)
    }

    private data class Result(val exitCode: Int, val output: String)

    private companion object {
        const val VERSION = "0.3.100007"
        const val SOURCE = "receptor-bash-busybox-source.tar.gz"
        const val SUMS = "SHA256SUMS"
        val COMMIT = "a".repeat(40)
        val REPOSITORY = tree.root.resolve("apps/android/gradle.properties").readLines()
            .first { it.startsWith("receptor.repository=") }.substringAfter("=")
        val PUBLISHED = mapOf(
            "receptor.apk" to "receptor-$VERSION.apk",
            "receptor-code.apk" to "receptor-connection-$VERSION.apk",
            "receptor-screen.apk" to "screen-release.apk",
            "receptor-pin-unlock.apk" to "pin-release.apk",
            "receptor-texts.apk" to "sms-release.apk",
            "sandbox-offline1.apk" to "sandbox-apks/sandbox-offline1.apk",
            "sandbox-offline2.apk" to "sandbox-apks/sandbox-offline2.apk",
            "sandbox-offline3.apk" to "sandbox-apks/sandbox-offline3.apk",
            "sandbox-offline4.apk" to "sandbox-apks/sandbox-offline4.apk",
            "sandbox-online1.apk" to "sandbox-apks/sandbox-online1.apk",
            "sandbox-online2.apk" to "sandbox-apks/sandbox-online2.apk",
            "sandbox-online3.apk" to "sandbox-apks/sandbox-online3.apk",
            "sandbox-online4.apk" to "sandbox-apks/sandbox-online4.apk",
        )
    }
}
