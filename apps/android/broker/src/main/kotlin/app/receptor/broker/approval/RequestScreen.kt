package app.receptor.broker.approval

import app.receptor.uikit.page.ShortPageArrangement
import app.receptor.uikit.page.pageColumn
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.receptor.broker.apps.AppAccess
import app.receptor.broker.ApprovalActivity
import app.receptor.broker.approval.Approvals
import app.receptor.broker.BrokerApp
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.R
import app.receptor.uikit.page.Band
import app.receptor.uikit.page.DecisionHeading
import app.receptor.uikit.control.ButtonStack
import app.receptor.uikit.page.Para
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.control.FilledButton
import app.receptor.uikit.control.OutlinedButton
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.broker.ui.RequestTopBar
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.page.scrolled
import kotlinx.coroutines.flow.first
import receptor.core.policy.AgentMode
import receptor.core.policy.ModeText

private const val ENTRANCE_MS = 200

@Composable
internal fun ApprovalActivity.RequestScreen(r: Approvals.Request, position: String?, lastResult: RequestResult?, onRanOut: () -> Unit) {
    val c = ReceptorTheme.colors
    val t = ReceptorTheme.type
    val scroll = rememberScrollState()
    @Suppress("UNUSED_VARIABLE") val unlockTick = tick.longValue
    val hideDetail = lockedScreenHidesRequestDetail()
    val modeTitle = if (hideDetail || r.kind == Approvals.Kind.SIGN_IN) null else {
        OwnerPermissions.findAgent(BrokerApp.of(this), r.connectionId)?.let { ModeText.toTitle(it.view) }
    }
    var fingerprintProblem by remember(r.id) { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(r.id, stateSaver = SignInDraft.saver) {
        mutableStateOf(SignInDraft.build(r))
    }
    var excluded by rememberSaveable(r.id) { mutableStateOf(emptySet<AppAccess>()) }
    val signIn = draft.takeIf { r.kind == Approvals.Kind.SIGN_IN }
    val showsModes = signIn?.page == SignInDraft.Page.MODE
    val showsReplace = !r.isReconnect && signIn?.page == SignInDraft.Page.REPLACE
    val goBack: (() -> Unit)? = if (hideDetail || signIn?.hasPreviousPage != true) null else {
        {
            fingerprintProblem = null
            draft = draft.withPreviousPage()
        }
    }
    BackHandler(enabled = goBack != null) { goBack?.invoke() }
    val reduce = ReceptorTheme.reduceMotion
    val rise = remember(r.id) { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(r.id) { rise.animateTo(1f, tween(ENTRANCE_MS)) }
    val armFrom: suspend () -> Unit = remember(r.id) { { androidx.compose.runtime.snapshotFlow { rise.value }.first { it >= 1f } } }

    androidx.compose.runtime.CompositionLocalProvider(app.receptor.uikit.control.LocalArmFrom provides armFrom) {
        if (goBack != null && signIn?.page == SignInDraft.Page.SANDBOX) {
            SignInSandbox(r, signIn, fingerprintProblem, { fingerprintProblem = it }, onRanOut, goBack)
            return@CompositionLocalProvider
        }
        LaunchedEffect(signIn?.page) { scroll.scrollTo(0) }

        val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val risen = Modifier.graphicsLayer {
            alpha = rise.value
            translationY = (1f - rise.value) * Dimens.inset.toPx()
        }

        @Composable
        fun Content(modifier: Modifier, column: Modifier) {
            Column(
                modifier.verticalScroll(scroll).then(column).padding(horizontal = Dimens.margin).then(risen)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            ) {
                lastResult?.let {
                    Spacer(Modifier.height(Dimens.stackGap))
                    Text(it.toText(hideDetail, this@RequestScreen::getStringWithArgs), style = t.small, color = c.text2, modifier = Modifier.padding(horizontal = Dimens.unit))
                }
                val band = r.band
                Spacer(Modifier.height(if (band == null) Dimens.labelGap else Dimens.unit))
                if (band != null) {
                    Band(band)
                    Spacer(Modifier.height(Dimens.labelGap))
                }
                val shared = SignInOffer.listShared(BrokerApp.of(this@RequestScreen), r.offer)
                val title = when {
                    hideDetail -> r.toPublicTitle(this@RequestScreen)
                    r.addition != null -> r.title
                    showsModes && asksOnlyToConnect(r.offer, shared) -> stringResource(R.string.approval_connect_title, r.who)
                    showsModes -> stringResource(R.string.approval_choose_mode, r.who)
                    showsReplace -> stringResource(R.string.approval_replace_title, r.clientName)
                    else -> r.title
                }
                if (signIn != null) DecisionHeading(title)
                else Text(title,
                    style = t.title, color = c.text, modifier = Modifier.padding(horizontal = Dimens.unit).semantics { heading() })
                Spacer(Modifier.height(Dimens.inset))
                if (!hideDetail) {
                    r.addition?.let { AdditionDetail(it) }
                    if (showsModes) {
                        val app = BrokerApp.of(this@RequestScreen)
                        SignInMode(app.features, r.who, draft, shared, { findSignInSandboxRefusal(app, it) }, r.offer, r.retry?.mode ?: AgentMode.AT_SIGN_IN) { draft = it }
                        if (mustBeToldToReturn(app, r)) Para(stringResource(R.string.connect_finish_return_line), top = Dimens.labelGap)
                    } else if (showsReplace) {
                        SignInReplace(r.replaceable, draft) { draft = it }
                    } else {
                        if (r.startsCamera) {
                            Text(stringResource(R.string.camera_scope), style = t.body, color = c.text, modifier = Modifier.padding(horizontal = Dimens.unit))
                            Spacer(Modifier.height(Dimens.inset))
                        }
                        Detail(r, modeTitle)
                        if (r.kind == Approvals.Kind.WORK_IN_APP) {
                            Spacer(Modifier.height(Dimens.inset))
                            app.receptor.broker.ui.AppAccessRows({ it !in excluded }) { access, on ->
                                excluded = if (on) excluded - access else excluded + access
                            }
                            Spacer(Modifier.height(Dimens.inset))
                            WorkInAppNote(r, excluded)
                        }
                    }
                }
                Spacer(Modifier.height(Dimens.labelGap))
            }
        }

        @Composable
        fun AnswerColumn(modifier: Modifier) {
            Column(modifier.padding(horizontal = Dimens.margin).navigationBarsPadding().padding(top = Dimens.inset, bottom = Dimens.stackGap).then(risen)) {
                Countdown(r, onRanOut)
                Spacer(Modifier.height(Dimens.inset))
                fingerprintProblem?.let {
                    Text(it, style = t.small, color = c.danger, modifier = Modifier.padding(bottom = Dimens.stackGap))
                }
                if (hideDetail) {
                    ButtonStack {
                        FilledButton(stringResource(R.string.approval_unlock_to_see), { unlockToReview() }, Modifier.fillMaxWidth(), arming = true, armKey = r.id)
                        OutlinedButton(stringResource(if (r.kind == Approvals.Kind.SIGN_IN) R.string.approval_dont_connect else R.string.approval_dont_allow), { decline(r) }, Modifier.fillMaxWidth(), arming = true, armKey = r.id)
                    }
                } else if (signIn != null) {
                    SignInAnswers(r, signIn, onChange = { draft = it }, onProblem = { fingerprintProblem = it })
                } else {
                    Answers(r, excluded, onProblem = { fingerprintProblem = it })
                }
            }
        }

        Column(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
            RequestTopBar(
                onUp = goBack,
                position = position,
                scrolled = scroll.scrolled,
                column = if (landscape) Modifier.displayCutoutPadding() else Modifier.pageColumn(),
            )
            if (landscape) {
                Row(Modifier.weight(1f).displayCutoutPadding()) {
                    Content(Modifier.weight(2f).fillMaxHeight(), Modifier)
                    androidx.compose.material3.VerticalDivider(thickness = Dimens.divider, color = c.divider)
                    AnswerColumn(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()))
                }
            } else {
                val isDecision = signIn != null && !hideDetail
                Column(Modifier.weight(1f), verticalArrangement = ShortPageArrangement) {
                    Content(Modifier.weight(1f, fill = !isDecision), Modifier.pageColumn())
                    if (scroll.canScrollForward) androidx.compose.material3.HorizontalDivider(thickness = Dimens.divider, color = c.divider)
                    AnswerColumn(Modifier.pageColumn())
                }
            }
        }
    }
}
