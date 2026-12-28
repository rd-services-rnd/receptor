package app.receptor.uikit.fingerprint

import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import app.receptor.uikit.theme.Dimens
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.LifecycleStartEffect
import app.receptor.uikit.R
import receptor.core.FailureRecorder

class Fingerprint internal constructor(private val attempts: FingerprintAttempts) {
    internal var problem by mutableStateOf<FingerprintProblem?>(null)
        private set
    var isAsking by mutableStateOf(false)
        private set
    private var retry: (() -> Unit)? = null
    private var giveUp: (() -> Unit)? = null

    fun ask(title: String, subtitle: String? = null, onGivenUp: () -> Unit = {}, then: () -> Unit) {
        end()
        giveUp = onGivenUp
        prompt(title, subtitle, then)
    }

    private fun prompt(title: String, subtitle: String?, then: () -> Unit) {
        retry = { prompt(title, subtitle, then) }
        problem = null
        isAsking = true
        attempts.ask(
            title,
            subtitle,
            onSuccess = {
                giveUp = null
                end()
                then()
            },
            onProblem = { if (it == null) end() else showProblem(it) },
        )
    }

    fun end() {
        val givenUp = giveUp
        giveUp = null
        attempts.end()
        retry = null
        problem = null
        isAsking = false
        givenUp?.invoke()
    }

    private fun showProblem(shown: FingerprintProblem) {
        problem = shown
        isAsking = false
    }

    internal fun tryAgain() { retry?.invoke() }
}

@Composable
fun rememberFingerprint(
    recordFailure: FailureRecorder,
    problemSheet: Modifier = Modifier,
    securePolicy: SecureFlagPolicy = SecureFlagPolicy.Inherit,
    openSecurity: () -> Unit,
): Fingerprint {
    val context = LocalContext.current
    val fp = remember(context) { Fingerprint(FingerprintAttempts(context, recordFailure)) }
    LifecycleStartEffect(fp) {
        onStopOrDispose { fp.end() }
    }
    val problem = fp.problem
    if (problem != null) {
        Sheet(onDismiss = { fp.end() }, modifier = problemSheet, securePolicy = securePolicy) {
            val text = problem.toText(context)
            SheetTitle(stringResource(R.string.common_fingerprint_problem_title))
            Para(text, top = Dimens.labelGap)
            Gap(Dimens.section)
            ButtonStack {
                when (problem) {
                    FingerprintProblem.NoneEnrolled -> FilledButton(stringResource(R.string.common_open_security), {
                        fp.end()
                        openSecurity()
                    }, Modifier.fillMaxWidth())
                    FingerprintProblem.Lockout -> OutlinedButton(stringResource(R.string.common_close), { fp.end() }, Modifier.fillMaxWidth())
                    FingerprintProblem.Unavailable, is FingerprintProblem.Failed -> {
                        FilledButton(stringResource(R.string.common_try_again), { fp.tryAgain() }, Modifier.fillMaxWidth())
                        OutlinedButton(stringResource(R.string.common_cancel), { fp.end() }, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
    return fp
}
