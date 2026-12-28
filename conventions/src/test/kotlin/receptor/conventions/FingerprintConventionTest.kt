package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FingerprintConventionTest {
    @Test fun onlyTheFingerprintPromptBuildsABiometricPrompt() {
        val builders = listMainFiles().filter { BUILDER in it.text }.map { it.path.substringAfterLast('/') }
        assertEquals(listOf(PROMPT_FILE), builders)
    }

    @Test fun everyBiometricPromptAllowsOnlyStrongBiometrics() {
        val prompt = listMainFiles().single { it.path.endsWith("/$PROMPT_FILE") }.text
        assertEquals(listOf(STRONG_ONLY), ALLOWED.findAll(prompt).map { it.groupValues[1] }.toList())
        assertEquals(1, BUILDER.findAll(prompt).count())
        for (weaker in listOf("BIOMETRIC_WEAK", "DEVICE_CREDENTIAL", "setDeviceCredentialAllowed")) assertTrue(weaker !in prompt, weaker)
    }

    @Test fun onlyOneFileChecksForAFingerprintAndItAsksForStrongBiometrics() {
        val checks = listMainFiles().flatMap { file ->
            CAN_AUTHENTICATE.findAll(file.text).map { file.path.substringAfterLast('/') to it.groupValues[1] }
        }
        assertEquals(listOf(READINESS_FILE to STRONG_BY_NAME), checks)
    }

    private fun listMainFiles() = (SourceTree.KOTLIN_MODULES - ModuleFolder.CONVENTIONS.moduleName).flatMap(tree::kotlinFiles).filter { "/src/main/" in it.path }
        .also { requireFound("main Kotlin files", it.size, 600) }

    private companion object {
        const val PROMPT_FILE = "FingerprintPrompt.kt"
        const val READINESS_FILE = "FingerprintReadiness.kt"
        const val STRONG_ONLY = "BiometricManager.Authenticators.BIOMETRIC_STRONG"
        const val STRONG_BY_NAME = "BIOMETRIC_STRONG"
        val BUILDER = Regex("""BiometricPrompt\.Builder""")
        val ALLOWED = Regex("""setAllowedAuthenticators\(([^)]*)\)""")
        val CAN_AUTHENTICATE = Regex("""canAuthenticate\(([^)]*)\)""")
    }
}
