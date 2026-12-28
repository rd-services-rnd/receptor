package app.receptor.uikit.fingerprint

import android.hardware.biometrics.BiometricManager

internal class FakePrompts {
    private class Prompt(val onSuccess: () -> Unit, val onProblem: (FingerprintProblem?) -> Unit)

    private val shown = mutableListOf<Prompt>()
    val cancelled = mutableListOf<Int>()
    val count get() = shown.size
    var status = BiometricManager.BIOMETRIC_SUCCESS

    fun buildAttempts() = FingerprintAttempts({ status }, { "text $it" }) { _, _, onSuccess, onProblem ->
        val index = shown.size
        shown += Prompt(onSuccess, onProblem)
        val cancel: () -> Unit = { cancelled += index }
        cancel
    }

    fun succeed(index: Int) = shown[index].onSuccess()
    fun fail(index: Int, problem: FingerprintProblem?) = shown[index].onProblem(problem)
}
