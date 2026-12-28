package app.receptor.broker.approval

import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.page.Card
import app.receptor.uikit.page.Field
import app.receptor.uikit.page.Gap
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Glyphs
import app.receptor.uikit.theme.ReceptorTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerApp
import app.receptor.broker.R
import app.receptor.broker.ui.*
import app.receptor.broker.ui.screens.SetupPage
import app.receptor.broker.ui.screens.agent.StarterSitesOffer
import receptor.core.policy.InternetAccess
import receptor.core.sandbox.SandboxPlan

@Composable
internal fun ApprovalActivity.SignInSandbox(
    request: Approvals.Request,
    draft: SignInDraft,
    problem: String?,
    onProblem: (String?) -> Unit,
    onRanOut: () -> Unit,
    onBack: () -> Unit,
) {
    val code = draft.mode.settings.code
    val internet = draft.mode.settings.internet
    val app = BrokerApp.of(this)
    val currentTick = tick.longValue
    val plan = remember(code, currentTick) { app.sandboxes.getPlan(null, code) }
    val allowed = remember(currentTick) { app.prefs.allowedSites() }
    val blocked = remember(currentTick) { app.prefs.blockedSites() }
    val allowedCount = allowed.size
    val asker = rememberPermissionAsker(app)
    SetupPage(
        stringResource(R.string.approval_set_up_sandbox), onUp = onBack,
        buttons = {
            Countdown(request, onRanOut)
            problem?.let { Text(it, style = ReceptorTheme.type.small, color = ReceptorTheme.colors.danger) }
            val fingerprintProblem = rememberFingerprintProblem()
            when {
                plan is SandboxPlan.Refuse -> Para(stringResource(toNoSandboxText(plan.code)), quiet = true)
                fingerprintProblem == null -> FilledButton(stringResource(R.string.approval_sandbox_reuse_connect), {
                    val refused = findSignInSandboxRefusal(app, draft.mode)
                    if (refused == null) approveSignIn(request, draft, onProblem) else onProblem(getString(toNoSandboxText(refused)))
                }, Modifier.fillMaxWidth(), icon = Glyphs.fingerprint, arming = true, armKey = request.id)
                else -> NoFingerprint(fingerprintProblem)
            }
            OutlinedButton(stringResource(R.string.approval_sandbox_other_mode), onBack, Modifier.fillMaxWidth())
        },
    ) {
        Gap(Dimens.labelGap)
        val lineRes = when (internet) {
            InternetAccess.OFF -> R.string.approval_sandbox_offline_line
            InternetAccess.ALLOWED_SITES -> R.string.approval_sandbox_allowed_line
            InternetAccess.ANY_SITE -> R.string.approval_sandbox_online_line
        }
        val internetValue = toInternetValue(internet, allowedCount, LocalContext.current::getStringWithArgs)
        Para(stringResource(lineRes), quiet = true)
        Gap(Dimens.inset)
        Card {
            Field(stringResource(R.string.approval_sandbox_files), stringResource(R.string.approval_sandbox_files_value, request.who))
            Field(stringResource(R.string.approval_sandbox_internet), internetValue)
            Field(stringResource(R.string.approval_sandbox_phone_data), stringResource(R.string.approval_sandbox_data_value, request.who))
        }
        SandboxInternetNote(internet)
        Gap(Dimens.labelGap)
        StarterSitesOffer(internet, allowed, blocked, asker)
    }
}
