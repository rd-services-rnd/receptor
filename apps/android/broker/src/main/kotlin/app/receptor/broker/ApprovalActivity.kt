package app.receptor.broker

import app.receptor.uikit.page.LocalRowsKeepTheirShape
import app.receptor.broker.approval.ApprovalGuard
import app.receptor.broker.approval.ApprovalKey
import app.receptor.broker.approval.Approvals
import app.receptor.broker.apps.AppAccess
import app.receptor.broker.notify.BrokerNotifications
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import app.receptor.broker.approval.Gone
import app.receptor.broker.approval.RanOut
import app.receptor.broker.approval.RequestResult
import app.receptor.broker.approval.RequestScreen
import app.receptor.broker.approval.SignInDraft
import app.receptor.broker.approval.findFingerprintDetail
import app.receptor.broker.approval.findNextRequest
import app.receptor.broker.approval.firstPaintBar
import app.receptor.broker.approval.firstPaintPage
import app.receptor.broker.approval.hasRanOut
import app.receptor.broker.approval.isAskedAgainBy
import app.receptor.uikit.fingerprint.FingerprintPrompt
import app.receptor.uikit.fingerprint.FingerprintProof
import app.receptor.broker.ui.BrokerTheme
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.uikit.fingerprint.toText
import kotlinx.coroutines.launch
import receptor.core.approval.FingerprintUse
import receptor.core.auth.SignInTarget
import receptor.core.policy.AgentMode

class ApprovalActivity : ComponentActivity() {
    private val requestId = mutableStateOf<String?>(null)
    internal val tick = mutableLongStateOf(0L)
    private var shown: Approvals.Request? = null
    private var isResumed by mutableStateOf(false)
    private var lastResult by mutableStateOf<RequestResult?>(null)
    private var launchingCamera: receptor.core.policy.CameraSessions.Session? = null
    private var actingRequestId: String? = null
    private var activePromptSignal: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setHideOverlayWindows(true)
        window.decorView.filterTouchesWhenObscured = true
        val savedId = savedInstanceState?.getString(STATE_REQUEST_ID)
        if (savedId != null) {
            ApprovalGuard.showRequest(this, null)
            requestId.value = savedId
        } else {
            pick(intent)
        }
        val compose = androidx.compose.ui.platform.ComposeView(this).apply {
            filterTouchesWhenObscured = true
            setContent {
                BrokerTheme {
                    CompositionLocalProvider(LocalRowsKeepTheirShape provides true) { RequestHost(tick.longValue) }
                }
            }
        }
        val page = firstPaintPage()
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(page))
        val root = android.widget.FrameLayout(this).apply {
            setBackgroundColor(page)
            addView(firstPaintBar(), android.widget.FrameLayout.LayoutParams(-1, -2))
        }
        setContentView(root)
        attachAfterFirstFrame(root, compose)
        lifecycleScopeLaunch()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        requestId.value?.let { outState.putString(STATE_REQUEST_ID, it) }
    }

    private fun attachAfterFirstFrame(root: android.widget.FrameLayout, compose: android.view.View) {
        android.view.Choreographer.getInstance().postFrameCallback {
            if (isFinishing || isDestroyed) return@postFrameCallback
            root.post {
                if (isFinishing || isDestroyed) return@post
                root.addView(compose, android.widget.FrameLayout.LayoutParams(-1, -1))
            }
        }
    }

    private fun lifecycleScopeLaunch() {
        lifecycleScope.launch { BrokerApp.of(this@ApprovalActivity).changes.collect { tick.longValue = it } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val previous = shown ?: current()
        val previousId = requestId.value
        pick(intent)
        val nextId = requestId.value
        if (previousId != nextId) {
            cancelActivePrompt()
            actingRequestId = null
            lastResult = null
        }
        val next = current()
        if (previous != null && previous.id != next?.id) keepInShadeWhileUnanswered(previous)
        shown = next
        if (next != null) BrokerNotifications.quietWhileShown(this, next)
    }

    private fun pick(intent: Intent?) {
        ApprovalGuard.showRequest(this, null)
        val approvals = BrokerApp.of(this).approvals
        requestId.value = receptor.core.android.RequestIdInput.parse(intent?.getStringExtra(EXTRA_ID)).findId { approvals.pending().firstOrNull()?.id }
    }

    override fun onStart() {
        super.onStart()
        ApprovalGuard.show(this)
    }

    override fun onResume() {
        super.onResume()
        BrokerApp.of(this).onActivityResumed()
        isResumed = true
        tick.longValue = System.nanoTime()
        current()?.let { r -> shown = r; BrokerNotifications.quietWhileShown(this, r) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) tick.longValue = System.nanoTime()
    }

    override fun onPause() {
        val app = BrokerApp.of(this)
        launchingCamera?.takeUnless { it.launchFinished.isCompleted }?.let { app.camera.sessions.end(it) }
        app.onActivityPaused()
        ApprovalGuard.showRequest(this, null)
        isResumed = false
        shown?.let(::keepInShadeWhileUnanswered)
        if (isFinishing) requestId.value?.let(BrokerApp.of(this).approvals::closeUnanswered)
        super.onPause()
    }

    override fun onStop() {
        ApprovalGuard.hide(this)
        super.onStop()
    }

    override fun onDestroy() {
        cancelActivePrompt()
        actingRequestId = null
        super.onDestroy()
    }

    private fun cancelActivePrompt() {
        activePromptSignal?.cancel()
        activePromptSignal = null
    }

    private fun keepInShadeWhileUnanswered(r: Approvals.Request) {
        val open = BrokerApp.of(this).approvals.find(r.id) ?: return
        if (System.currentTimeMillis() < open.endsAt) BrokerNotifications.restore(this, open)
    }

    private fun current(): Approvals.Request? = requestId.value?.let { BrokerApp.of(this).approvals.find(it) }

    @Composable
    private fun RequestHost(changedAt: Long) {
        val app = BrokerApp.of(this)
        val id = requestId.value
        val request = remember(id, changedAt) { id?.let(app.approvals::find) }
        var ranOut by remember(id) { mutableStateOf(false) }
        val nowMs = System.currentTimeMillis()
        val ended = remember(id, changedAt) { id?.let(app.approvals::ended) }
        val isOver = ranOut || hasRanOut(request, ended, wasOnScreen = shown?.id == id, nowMs)
        val active = request?.takeIf { !isOver }
        val actionable = active.takeIf { isResumed }
        androidx.compose.runtime.SideEffect { ApprovalGuard.showRequest(this, actionable) }
        when {
            active != null -> {
                shown = active
                val queue = app.approvals.pending()
                val position = if (queue.size > 1) stringResource(R.string.approval_position, queue.indexOfFirst { it.id == active.id } + 1, queue.size) else null
                androidx.compose.runtime.key(active.id) {
                    RequestScreen(active, position, lastResult, onRanOut = { ranOut = true })
                }
            }
            id != null && isOver -> {
                val result = RequestResult.buildRanOut(ended?.who ?: request?.who, isAddition = ended?.isAddition ?: (request?.addition != null))
                RanOut(id, result.toHeading(lockedScreenHidesRequestDetail(), this::getStringWithArgs),
                    isAnotherWaiting = findNextRequest(app.approvals.pending(), id, nowMs) != null, onEnd = { showNextOrFinish(result) })
            }
            else -> {
                val next = shown?.takeIf { it.id == id }?.let { app.approvals.pending().lastOrNull(it::isAskedAgainBy) }
                if (next == null) Gone(ended) else androidx.compose.runtime.LaunchedEffect(next.id) { showNext(next, result = null) }
            }
        }
    }

    internal fun unlockToReview() {
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { tick.longValue = System.nanoTime() }
        })
    }

    internal fun decline(r: Approvals.Request) =
        answerAndAdvance(r, Approvals.Reply(false), R.string.approval_toast_not_allowed)

    internal fun blockSite(r: Approvals.Request) =
        answerAndAdvance(r, Approvals.Reply(false, blockSite = true), R.string.approval_toast_site_blocked)

    internal fun declineWrongNumber(r: Approvals.Request, pickedNumber: String) =
        answerAndAdvance(r, Approvals.Reply(false, pickedNumber = pickedNumber), R.string.approval_toast_number_mismatch)

    private fun answerAndAdvance(r: Approvals.Request, reply: Approvals.Reply, @StringRes resultText: Int) {
        if (actingRequestId != null) return
        actingRequestId = r.id
        val answered = BrokerApp.of(this).approvals.answer(r.id, reply)
        showNextOrFinish(RequestResult(resultText).takeIf { answered })
    }

    internal fun pauseAll(r: Approvals.Request) {
        if (actingRequestId != null) return
        actingRequestId = r.id
        val app = BrokerApp.of(this)
        app.approvals.answer(r.id, Approvals.Reply(false, pause = true))
        app.pause("a request")
        toast(getString(R.string.approval_toast_paused))
        shown = null
        finish()
    }

    internal fun approveSignIn(r: Approvals.Request, draft: SignInDraft, onProblem: (String?) -> Unit) {
        approve(r, onProblem, draft)
    }

    internal fun approve(r: Approvals.Request, onProblem: (String?) -> Unit, signIn: SignInDraft? = null, excludedAppAccess: Set<AppAccess> = emptySet()) {
        if (actingRequestId != null) return
        onProblem(null)
        val signer = ApprovalKey.findOrCreateSigner()
        if (signer == null) { onProblem(getString(R.string.approval_no_signing_key)); return }
        actingRequestId = r.id
        val prompt = FingerprintPrompt.build(this, r.title, null, FingerprintUse.APPROVAL, BrokerLog::recordFailure) {
            if (lockedScreenHidesRequestDetail()) null else findFingerprintDetail(r, this@ApprovalActivity::getStringWithArgs)?.take(300)
        }
        var signal: CancellationSignal? = null
        signal = prompt.authenticate(FingerprintProof.Signed(signer), onSuccess = { result ->
            if (activePromptSignal === signal) activePromptSignal = null
            actingRequestId = null
            if (isFinishing || isDestroyed) return@authenticate
            val sig = result.cryptoObject?.signature
            if (sig == null) {
                BrokerLog.recordFailure("Approval biometric result missing signature")
                onProblem(getString(R.string.approval_no_signing_key))
                return@authenticate
            }
            val signature = try {
                sig.update(r.payload(excludedAppAccess))
                sig.sign()
            } catch (e: Exception) {
                BrokerLog.recordFailure("Approval signature signing failed")
                onProblem(getString(R.string.approval_no_signing_key))
                return@authenticate
            }
            val app = BrokerApp.of(this)
            val camera = if (r.startsCamera) app.camera.sessions.active()?.takeIf { it.actor == r.connectionId } else null
            val answered = app.approvals.answer(r.id, Approvals.Reply(
                true,
                mode = signIn?.mode ?: AgentMode.AT_SIGN_IN,
                signature = signature,
                pickedNumber = signIn?.pickedNumber,
                excludedAbilities = signIn?.excluded.orEmpty(),
                excludedAppAccess = excludedAppAccess,
                target = signIn?.target ?: SignInTarget.NewAgent,
            ))
            val notice = RequestResult(R.string.approval_toast_approved).takeIf { answered }
            if (answered && camera != null) {
                launchingCamera = camera
                lifecycleScope.launch {
                    camera.launchFinished.await()
                    launchingCamera = null
                    if (!isFinishing && requestId.value == r.id) showNextOrFinish(notice)
                }
            } else showNextOrFinish(notice)
        }, onProblem = { problem ->
            if (activePromptSignal === signal) activePromptSignal = null
            actingRequestId = null
            if (isFinishing || isDestroyed) return@authenticate
            if (problem != null) onProblem(problem.toText(this))
        })
        if (!signal.isCanceled && actingRequestId == r.id) {
            activePromptSignal = signal
        }
    }

    private fun showNextOrFinish(result: RequestResult?) {
        val next = findNextRequest(BrokerApp.of(this).approvals.pending(), requestId.value, System.currentTimeMillis())
        if (next != null) return showNext(next, result)
        ApprovalGuard.showRequest(this, null)
        cancelActivePrompt()
        result?.takeIf { it.isAnswer }?.let { toast(getString(it.text)) }
        shown = null
        finish()
    }

    private fun showNext(next: Approvals.Request, result: RequestResult?) {
        ApprovalGuard.showRequest(this, null)
        cancelActivePrompt()
        actingRequestId = null
        lastResult = result
        requestId.value = next.id
        setIntent((intent?.let(::Intent) ?: Intent()).putExtra(EXTRA_ID, next.id))
        shown = next
        BrokerNotifications.quietWhileShown(this, next)
    }

    private fun toast(text: String) = Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()

    internal fun checkFingerprintAgain() { tick.longValue = System.nanoTime() }

    internal fun lockedScreenHidesRequestDetail(): Boolean =
        getSystemService(KeyguardManager::class.java).isKeyguardLocked && lockScreenHidesContent()

    private fun lockScreenHidesContent(): Boolean = BrokerLog.catchAndRecordFailure("Lock screen notification visibility lookup failed") {
        Settings.Secure.getInt(contentResolver, "lock_screen_allow_private_notifications", 0) == 0
    }.getOrDefault(true)

    companion object {
        const val EXTRA_ID = "id"
        private const val STATE_REQUEST_ID = "request_id"
    }
}
