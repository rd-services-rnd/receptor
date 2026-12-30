package app.receptor.broker.approval

import app.receptor.uikit.R as KitR
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.receptor.broker.apps.AppAccess
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.approval.Approvals
import app.receptor.broker.R
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.control.QuietAnswerButton
import app.receptor.uikit.control.QuietButton
import app.receptor.uikit.fingerprint.FingerprintProblem
import app.receptor.uikit.fingerprint.findFingerprintProblem
import app.receptor.uikit.fingerprint.toText
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.control.TonalButton
import app.receptor.broker.ui.openSecurity

@Composable
internal fun ApprovalActivity.Answers(r: Approvals.Request, excludedAppAccess: Set<AppAccess>, onProblem: (String?) -> Unit) {
    ButtonStack {
        val yes = when (r.kind) {
            Approvals.Kind.WORK_IN_APP -> stringResource(R.string.approval_allow_app, r.appLabel ?: stringResource(R.string.approval_this_app))
            Approvals.Kind.ALLOW_SITE -> stringResource(R.string.common_allow_site, r.sitePattern?.canonical.orEmpty())
            else -> when {
                r.steps.size > 1 -> stringResource(R.string.approval_approve_all, r.steps.size)
                else -> stringResource(R.string.approval_approve_with_fingerprint)
            }
        }
        val problem = rememberFingerprintProblem()
        if (problem == null) FilledButton(yes, { approve(r, onProblem = onProblem, excludedAppAccess = excludedAppAccess) }, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, arming = true, armKey = r.id)
        else NoFingerprint(problem)
        OutlinedButton(stringResource(R.string.approval_dont_allow), { decline(r) }, Modifier.fillMaxWidth(), arming = true, armKey = r.id)
    }
    Spacer(Modifier.height(Dimens.stackGap))
    if (r.kind == Approvals.Kind.ALLOW_SITE) {
        QuietAnswerButton(stringResource(R.string.approval_block_site, r.sitePattern?.canonical.orEmpty()), { blockSite(r) }, armKey = r.id, Modifier.fillMaxWidth())
    }
    QuietButton(stringResource(R.string.approval_pause), { pauseAll(r) }, Modifier.fillMaxWidth())
}

@Composable
internal fun ApprovalActivity.SignInAnswers(
    r: Approvals.Request,
    draft: SignInDraft,
    onChange: (SignInDraft) -> Unit,
    onProblem: (String?) -> Unit,
) {
    val problem = rememberFingerprintProblem()
    ButtonStack {
        if (draft.page == SignInDraft.Page.VERIFY) {
            r.match?.let { match ->
                MatchNumberPicker(match, onRight = { onChange(draft.copy(pickedNumber = it)) },
                    onWrong = { declineWrongNumber(r, it) }, armKey = r.id)
            }
        } else if (draft.page == SignInDraft.Page.REPLACE) {
            val kept = r.findReplaceable(draft.target)
            if (kept == null) {
                FilledButton(stringResource(R.string.connect_next), { onChange(draft.withNewAgent()) }, Modifier.fillMaxWidth(),
                    enabled = draft.target != null, arming = true, armKey = r.id)
            } else if (problem == null) {
                FilledButton(r.addition?.toYes() ?: stringResource(R.string.approval_reconnect, kept.connection.name), { approveSignIn(r, draft, onProblem) },
                    Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, arming = true, armKey = r.id)
            } else NoFingerprint(problem)
        } else if (problem == null || draft.mode.settings.code.runsCode) {
            val runsCode = draft.mode.settings.code.runsCode
            FilledButton(r.addition?.toYes() ?: stringResource(R.string.approval_connect, r.who), {
                if (runsCode) onChange(draft.copy(showsSandbox = true)) else approveSignIn(r, draft, onProblem)
            }, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint.takeUnless { runsCode }, arming = true, armKey = r.id)
        } else NoFingerprint(problem)
        OutlinedButton(stringResource(if (r.addition == null) R.string.approval_dont_connect else KitR.string.common_cancel), { decline(r) }, Modifier.fillMaxWidth(), arming = true, armKey = r.id)
    }
}

@Composable
internal fun ApprovalActivity.rememberFingerprintProblem(): FingerprintProblem? =
    remember(tick.longValue) { findFingerprintProblem(this) }

@Composable
internal fun ApprovalActivity.NoFingerprint(problem: FingerprintProblem) {
    Column {
        Text(problem.toText(this@NoFingerprint), style = ReceptorTheme.type.body, color = ReceptorTheme.colors.text)
        Spacer(Modifier.height(Dimens.stackGap))
        if (problem == FingerprintProblem.NoneEnrolled) {
            TonalButton(stringResource(KitR.string.common_open_security), { openSecurity(this@NoFingerprint) }, Modifier.fillMaxWidth())
        } else {
            TonalButton(stringResource(KitR.string.common_try_again), { checkFingerprintAgain() }, Modifier.fillMaxWidth())
        }
    }
}
