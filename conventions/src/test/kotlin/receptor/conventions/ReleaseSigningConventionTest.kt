package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReleaseSigningConventionTest {
    private val workflow = tree.root.resolve(".github/workflows/build.yml").readText()
    private val signing = workflow.substringAfter("\n  sign:\n").substringBefore("\n  publish-update:\n")

    @Test fun `only the signing job can read the release key`() {
        assertTrue("secrets.RECEPTOR_KEYSTORE_B64" in signing)
        assertFalse("secrets.RECEPTOR_KEY" in workflow.replace(signing, ""))
    }

    @Test fun `the signing job builds nothing`() {
        assertFalse("gradle" in signing)
    }

    @Test fun `main is always signed and a branch needs its own environment`() {
        val condition = signing.lineSequence().first { it.trim().startsWith("if:") }.trim()
        assertTrue(condition.startsWith("if: github.ref == 'refs/heads/main' || (github.event_name == 'workflow_dispatch' && inputs.sign_release"))
        assertTrue("environment: \${{ github.ref == 'refs/heads/main' && 'release-signing' || 'branch-signing' }}" in signing)
    }

    @Test fun `signed files go to a draft release and never to a public artifact`() {
        assertTrue(" --draft " in signing)
        assertFalse("actions/upload-artifact" in signing)
    }

    @Test fun `the release certificate is checked before any signed upload`() {
        assertTrue("gh release create" in signing)
        val beforeUpload = signing.substringBefore("gh release create")
        assertTrue("RELEASE_CERT_SHA256" in beforeUpload)
        assertTrue("tools/sign-release.sh" in beforeUpload)
        assertEquals(2, Regex("require_release_certificate \"\\\$file\"").findAll(tree.root.resolve("tools/sign-release.sh").readText()).count())
    }
}
