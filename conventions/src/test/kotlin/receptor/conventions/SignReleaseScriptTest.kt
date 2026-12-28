package receptor.conventions

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SignReleaseScriptTest {
    private val folder = createTempDirectory("sign-release").toFile()
    private val bundles = folder.resolve("signed").apply { mkdirs() }
    private val bundle = bundles.resolve("app.aab")
    private val javaTools = File(System.getProperty("java.home"), "bin")

    @AfterTest fun deleteFolder() {
        folder.deleteRecursively()
    }

    @Test fun `a bundle leaves with only the release certificate and the same contents`() {
        val releaseCertificate = createKey("release")
        createBundleSignedBy("throwaway")

        val result = signWithRelease(releaseCertificate)

        assertEquals(0, result.exitCode, result.output)
        assertEquals(listOf(releaseCertificate), listCertificates("-jarfile", bundle.path))
        assertEquals("contents", ZipFile(bundle).use { zip -> zip.getInputStream(zip.getEntry("base/app.txt")).readBytes().decodeToString() })
    }

    @Test fun `another key than the release key is refused`() {
        createKey("release")
        createBundleSignedBy("throwaway")

        val result = signWithRelease("0".repeat(64))

        assertNotEquals(0, result.exitCode)
        assertTrue("unexpected signing certificate" in result.output, result.output)
    }

    private fun createBundleSignedBy(alias: String) {
        ZipOutputStream(bundle.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("base/app.txt"))
            zip.write("contents".toByteArray())
        }
        createKey(alias)
        runRequired(javaTool("jarsigner"), "-keystore", keystore(alias).path, "-storepass", PASSWORD, bundle.path, alias)
    }

    private fun createKey(alias: String): String {
        runRequired(
            javaTool("keytool"), "-genkeypair", "-keystore", keystore(alias).path, "-storepass", PASSWORD,
            "-alias", alias, "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=$alias",
        )
        return listCertificates("-keystore", keystore(alias).path, "-storepass", PASSWORD, "-alias", alias, command = "-list").single()
    }

    private fun listCertificates(vararg arguments: String, command: String = "-printcert"): List<String> {
        val verbose = if (command == "-list") arrayOf("-v") else emptyArray()
        val output = runRequired(javaTool("keytool"), command, *verbose, *arguments)
        return Regex("""SHA256: ([0-9A-F:]+)""").findAll(output).map { it.groupValues[1].replace(":", "").lowercase() }.toList()
    }

    private fun signWithRelease(certificate: String) = run(
        "bash", tree.root.resolve("tools/sign-release.sh").path, bundles.path,
        variables = mapOf(
            "RECEPTOR_KEYSTORE" to keystore("release").path,
            "RECEPTOR_KEYSTORE_PASSWORD" to PASSWORD,
            "RECEPTOR_KEY_ALIAS" to "release",
            "RELEASE_CERT_SHA256" to certificate,
            "BUILD_TOOLS" to folder.path,
        ),
    )

    private fun keystore(alias: String) = folder.resolve("$alias.jks")

    private fun javaTool(name: String) = javaTools.resolve(name).path

    private fun runRequired(vararg command: String): String {
        val result = run(*command)
        assertEquals(0, result.exitCode, result.output)
        return result.output
    }

    private fun run(vararg command: String, variables: Map<String, String> = emptyMap()): Result {
        val process = ProcessBuilder(*command).redirectErrorStream(true).apply { environment().putAll(variables) }.start()
        val output = process.inputStream.bufferedReader().readText()
        return Result(process.waitFor(), output)
    }

    private data class Result(val exitCode: Int, val output: String)

    private companion object {
        const val PASSWORD = "throwaway-test-password"
    }
}
