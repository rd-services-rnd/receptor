package app.receptor.uikit.fingerprint

import android.content.Context
import receptor.core.FailureRecorder
import receptor.core.approval.FingerprintUse

class FingerprintAttempts internal constructor(
    private val checkStrongBiometric: () -> Int,
    private val getString: (Int) -> String,
    private val startPrompt: (
        title: String,
        subtitle: String?,
        onSuccess: () -> Unit,
        onProblem: (FingerprintProblem?) -> Unit,
    ) -> () -> Unit,
) {
    constructor(context: Context, recordFailure: FailureRecorder) : this(
        checkStrongBiometric = {
            checkStrongBiometric(context)
        },
        getString = context::getString,
        startPrompt = { title, subtitle, onSuccess, onProblem ->
            val signal = FingerprintPrompt.build(context, title, subtitle, FingerprintUse.OWNER_SETTING, recordFailure)
                .authenticate(FingerprintProof.Presence, { onSuccess() }, onProblem)
            val cancel: () -> Unit = { signal.cancel() }
            cancel
        },
    )

    private class Attempt(var cancelPrompt: () -> Unit = {})

    private var current: Attempt? = null

    fun ask(title: String, subtitle: String? = null, onSuccess: () -> Unit, onProblem: (FingerprintProblem?) -> Unit) {
        end()
        findStrongBiometricProblem(checkStrongBiometric(), getString)?.let {
            onProblem(it)
            return
        }
        val attempt = Attempt()
        current = attempt
        attempt.cancelPrompt = startPrompt(
            title,
            subtitle,
            { if (finish(attempt)) onSuccess() },
            { problem -> if (finish(attempt)) onProblem(problem) },
        )
    }

    fun end() {
        val ended = current
        current = null
        ended?.cancelPrompt?.invoke()
    }

    private fun finish(attempt: Attempt): Boolean {
        if (current !== attempt) return false
        current = null
        return true
    }
}
