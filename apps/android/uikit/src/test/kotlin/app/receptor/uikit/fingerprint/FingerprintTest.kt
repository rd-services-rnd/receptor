package app.receptor.uikit.fingerprint

import android.hardware.biometrics.BiometricManager
import app.receptor.uikit.R
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FingerprintTest {
    private val prompts = FakePrompts()
    private val fingerprint = Fingerprint(prompts.buildAttempts())
    private var saves = 0

    private fun askToSave() = fingerprint.ask("Save") { saves++ }

    @Test fun `only a phone with no fingerprint is told to set one up`() {
        fun problemFor(status: Int) = findStrongBiometricProblem(status) { "text $it" }
        assertNull(problemFor(BiometricManager.BIOMETRIC_SUCCESS))
        assertEquals(FingerprintProblem.NoneEnrolled, problemFor(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED))
        assertEquals(FingerprintProblem.Failed("text ${R.string.common_fingerprint_no_sensor}"), problemFor(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE))
        assertEquals(
            FingerprintProblem.Failed("text ${R.string.common_fingerprint_sensor_unavailable}"),
            problemFor(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE),
        )
        assertEquals(FingerprintProblem.Unavailable, problemFor(BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED))
    }

    @Test fun `try again asks for the same thing and saves once`() {
        prompts.status = BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE
        askToSave()
        assertTrue(fingerprint.problem is FingerprintProblem.Failed)

        prompts.status = BiometricManager.BIOMETRIC_SUCCESS
        fingerprint.tryAgain()
        assertNull(fingerprint.problem)
        prompts.succeed(0)
        assertEquals(1, saves)
    }

    @Test fun `nothing can be tried again after success`() {
        askToSave()
        prompts.succeed(0)
        fingerprint.tryAgain()
        assertEquals(1, prompts.count)
        assertEquals(1, saves)
    }

    @Test fun `nothing can be tried again after the owner dismisses the prompt`() {
        askToSave()
        prompts.fail(0, null)
        fingerprint.tryAgain()
        assertNull(fingerprint.problem)
        assertEquals(1, prompts.count)
        assertEquals(0, saves)
    }

    @Test fun `leaving the page clears the problem and what would be tried again`() {
        askToSave()
        prompts.fail(0, FingerprintProblem.Failed("refused"))
        fingerprint.end()
        fingerprint.tryAgain()
        assertNull(fingerprint.problem)
        assertEquals(1, prompts.count)
        assertEquals(0, saves)
    }

    @Test fun `a late answer after leaving the page changes nothing`() {
        askToSave()
        fingerprint.end()
        prompts.succeed(0)
        prompts.fail(0, FingerprintProblem.Lockout)
        assertEquals(listOf(0), prompts.cancelled)
        assertNull(fingerprint.problem)
        assertEquals(0, saves)
    }

    @Test fun `it is asking only while the prompt is open`() {
        askToSave()
        assertTrue(fingerprint.isAsking)
        prompts.fail(0, FingerprintProblem.Lockout)
        assertFalse(fingerprint.isAsking)

        fingerprint.tryAgain()
        assertTrue(fingerprint.isAsking)
        prompts.succeed(1)
        assertFalse(fingerprint.isAsking)

        askToSave()
        fingerprint.end()
        assertFalse(fingerprint.isAsking)
    }

    @Test fun `giving up is told once and only when nothing was approved`() {
        val events = mutableListOf<String>()
        fun ask(name: String) = fingerprint.ask(name, onGivenUp = { events += "$name given up" }) { events += "$name approved" }

        ask("dismissed")
        prompts.fail(0, null)
        fingerprint.end()

        ask("retried")
        prompts.fail(1, FingerprintProblem.Failed("refused"))
        fingerprint.tryAgain()
        prompts.succeed(2)
        fingerprint.end()

        ask("replaced")
        ask("left")
        fingerprint.end()
        assertEquals(listOf("dismissed given up", "retried approved", "replaced given up", "left given up"), events)
    }

    @Test fun `it never asks when no fingerprint can be checked`() {
        prompts.status = BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED
        askToSave()
        assertFalse(fingerprint.isAsking)
        assertEquals(FingerprintProblem.NoneEnrolled, fingerprint.problem)
    }
}
