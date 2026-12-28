package app.receptor.uikit.fingerprint

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FingerprintCompletionTest {
    private var cancelled = false
    private val results = mutableListOf<Any?>()
    private val completion = FingerprintCompletion<String>({ cancelled }, results::add, results::add)

    @Test fun negativeButtonDismissesOnlyOnce() {
        completion.dismiss()
        completion.dismiss()
        completion.problem(FingerprintProblem.Lockout)
        completion.succeed("proof")
        assertEquals(listOf<Any?>(null), results.toList())
    }

    @Test fun successEndsThePrompt() {
        completion.succeed("proof")
        completion.dismiss()
        completion.problem(FingerprintProblem.Lockout)
        assertEquals(listOf<Any?>("proof"), results.toList())
    }

    @Test fun errorEndsThePrompt() {
        completion.problem(FingerprintProblem.Lockout)
        completion.dismiss()
        completion.succeed("proof")
        assertEquals(listOf<Any?>(FingerprintProblem.Lockout), results.toList())
    }

    @Test fun cancelledSignalSuppressesAllOutcomes() {
        cancelled = true
        completion.dismiss()
        completion.problem(FingerprintProblem.Lockout)
        completion.succeed("proof")
        assertTrue(results.isEmpty())
    }
}
