package app.receptor.uikit.fingerprint

import android.hardware.biometrics.BiometricManager
import kotlin.test.Test
import kotlin.test.assertEquals

class FingerprintAttemptsTest {
    private val prompts = FakePrompts()
    private val attempts = prompts.buildAttempts()
    private val saved = mutableListOf<String>()
    private val problems = mutableListOf<FingerprintProblem?>()

    private fun askToSave(target: String) = attempts.ask("Save", onSuccess = { saved += target }, onProblem = problems::add)

    @Test fun successSavesOnceHoweverOftenAndroidReportsIt() {
        askToSave("first")
        prompts.succeed(0)
        prompts.succeed(0)
        prompts.fail(0, FingerprintProblem.Lockout)
        assertEquals(listOf("first"), saved)
        assertEquals(emptyList(), problems)
    }

    @Test fun anEndedAttemptIsCancelledAndNeverSaves() {
        askToSave("first")
        attempts.end()
        prompts.succeed(0)
        prompts.fail(0, FingerprintProblem.Lockout)
        assertEquals(listOf(0), prompts.cancelled)
        assertEquals(emptyList(), saved)
        assertEquals(emptyList(), problems)
    }

    @Test fun aNewTargetEndsTheAttemptBeforeIt() {
        askToSave("first")
        askToSave("second")
        prompts.succeed(0)
        assertEquals(emptyList(), saved)
        prompts.succeed(1)
        assertEquals(listOf(0), prompts.cancelled)
        assertEquals(listOf("second"), saved)
    }

    @Test fun aFinishedAttemptIsNotCancelledLater() {
        askToSave("first")
        prompts.succeed(0)
        attempts.end()
        assertEquals(emptyList(), prompts.cancelled)
    }

    @Test fun aDismissedPromptReportsNoProblemAndNeverSaves() {
        askToSave("first")
        prompts.fail(0, null)
        prompts.succeed(0)
        assertEquals(listOf<FingerprintProblem?>(null), problems)
        assertEquals(emptyList(), saved)
    }

    @Test fun aPromptThatCannotStartReportsItsProblemOnce() {
        val refused = FingerprintAttempts({ BiometricManager.BIOMETRIC_SUCCESS }, { "text $it" }) { _, _, _, onProblem ->
            onProblem(FingerprintProblem.Unavailable)
            val cancel: () -> Unit = { prompts.cancelled += 0 }
            cancel
        }
        refused.ask("Save", onSuccess = { saved += "first" }, onProblem = problems::add)
        refused.end()
        assertEquals(listOf<FingerprintProblem?>(FingerprintProblem.Unavailable), problems)
        assertEquals(emptyList(), prompts.cancelled)
    }

    @Test fun aPhoneThatCannotCheckAFingerprintShowsNoPrompt() {
        val reasons = mapOf(
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED to FingerprintProblem.NoneEnrolled,
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED to FingerprintProblem.Unavailable,
        )
        for ((status, problem) in reasons) {
            prompts.status = status
            askToSave("first")
            assertEquals(problem, problems.last())
        }
        assertEquals(0, prompts.count)
        assertEquals(emptyList(), saved)
    }
}
