package app.receptor.uikit.fingerprint

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import app.receptor.uikit.R
import receptor.core.FailureRecorder
import receptor.core.approval.FingerprintError
import receptor.core.approval.FingerprintFailure
import receptor.core.approval.FingerprintUse
import java.security.Signature

sealed interface FingerprintProof {
    data object Presence : FingerprintProof
    data class Signed(val signer: Signature) : FingerprintProof
}

internal class FingerprintCompletion<T>(
    private val isCancelled: () -> Boolean,
    private val onSuccess: (T) -> Unit,
    private val onProblem: (FingerprintProblem?) -> Unit,
) {
    private var finished = false

    fun dismiss() = problem(null)
    fun succeed(result: T) = finish { onSuccess(result) }
    fun problem(problem: FingerprintProblem?) = finish { onProblem(problem) }

    private inline fun finish(report: () -> Unit) {
        if (finished || isCancelled()) return
        finished = true
        report()
    }
}

class FingerprintPrompt private constructor(
    private val context: Context,
    private val use: FingerprintUse,
    private val recordFailure: FailureRecorder,
    private val createPrompt: (dismiss: () -> Unit) -> BiometricPrompt,
) {
    fun authenticate(
        proof: FingerprintProof,
        onSuccess: (BiometricPrompt.AuthenticationResult) -> Unit,
        onProblem: (FingerprintProblem?) -> Unit,
    ): CancellationSignal {
        val signal = CancellationSignal()
        val completion = FingerprintCompletion(signal::isCanceled, onSuccess, onProblem)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                completion.succeed(result)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (signal.isCanceled) return
                completion.problem(when (val failure = parseFingerprintError(errorCode).toFailure(use, errString.toString())) {
                    FingerprintFailure.Dismissed -> null
                    FingerprintFailure.Lockout -> FingerprintProblem.Lockout
                    FingerprintFailure.NoneEnrolled -> FingerprintProblem.NoneEnrolled
                    is FingerprintFailure.Failed -> FingerprintProblem.Failed(failure.reason)
                })
            }
        }
        try {
            val prompt = createPrompt(completion::dismiss)
            when (proof) {
                FingerprintProof.Presence -> prompt.authenticate(signal, context.mainExecutor, callback)
                is FingerprintProof.Signed -> prompt.authenticate(BiometricPrompt.CryptoObject(proof.signer), signal, context.mainExecutor, callback)
            }
        } catch (e: RuntimeException) {
            recordFailure("Biometric authentication start failed")
            completion.problem(FingerprintProblem.Unavailable)
            signal.cancel()
        }
        return signal
    }

    companion object {
        fun build(
            context: Context,
            title: String,
            subtitle: String?,
            use: FingerprintUse,
            recordFailure: FailureRecorder,
            description: () -> String? = { null },
        ): FingerprintPrompt {
            val detail = description()
            return FingerprintPrompt(context, use, recordFailure) { dismiss ->
                BiometricPrompt.Builder(context)
                    .setTitle(title)
                    .apply { subtitle?.let { setSubtitle(it) } }
                    .apply { detail?.let { setDescription(it) } }
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButton(context.getString(R.string.common_cancel), context.mainExecutor) { _, _ -> dismiss() }
                    .build()
            }
        }
    }
}

internal fun parseFingerprintError(code: Int): FingerprintError = when (code) {
    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED -> FingerprintError.USER_CANCELLED
    BiometricPrompt.BIOMETRIC_ERROR_CANCELED -> FingerprintError.CANCELLED
    NEGATIVE_BUTTON -> FingerprintError.NEGATIVE_BUTTON
    BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT -> FingerprintError.LOCKOUT
    BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT -> FingerprintError.LOCKOUT_PERMANENT
    BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS -> FingerprintError.NO_BIOMETRICS
    else -> FingerprintError.OTHER
}

private const val NEGATIVE_BUTTON = 13
