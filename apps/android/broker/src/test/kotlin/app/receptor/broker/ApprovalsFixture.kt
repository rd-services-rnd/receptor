package app.receptor.broker

import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.approval.ApprovalHooks
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.SignInOffer
import app.receptor.broker.approval.SignInRetry
import app.receptor.broker.storage.Prefs
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import receptor.core.abilities.AbilityId
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.auth.MatchNumber
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInPath
import receptor.core.auth.SignInTarget
import receptor.core.net.SitePattern
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.testIds

abstract class ApprovalsFixture {
    protected val events = mutableListOf<String>()
    protected val auditEntries = mutableListOf<Triple<AuditAction, String, String>>()
    protected val missedNotices = mutableListOf<Pair<String, String>>()
    protected val appRules = mutableMapOf<String, Prefs.AppRule>()
    protected val blockedSites = mutableListOf<SitePattern>()
    protected var nextTokenCounter = 0
    protected var nowCounter = 1_000L
    protected var createdConnection: Connection? = null
    protected var isSignatureValid = true
    protected var verifiedPayload: ByteArray? = null
    protected var replaceable = emptyList<OwnerPermissions.Agent>()
    protected val decidedTargets = mutableListOf<SignInTarget>()
    protected var offer: SignInOffer? = null
    protected var retry: SignInRetry? = null

    protected fun buildApprovals(
        signInTimeoutMs: Long = 30L,
        confirmTimeoutMs: Long = 30L,
        endCamera: () -> Unit = {},
    ): Approvals = Approvals(
        ApprovalHooks(
            endCamera = endCamera,
            signInTimeoutMs = signInTimeoutMs,
            confirmTimeoutMs = confirmTimeoutMs,
            nowMs = { nowCounter++ },
            nextToken = { "tok${++nextTokenCounter}" },
            ownerName = { "Owner" },
            getString = { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) },
            isAgentPaused = { false },
            withAgentPauseLock = { it() },
            isReceptorPaused = { false },
            isScreenShowing = { false },
            verifySignature = { payload, _ -> verifiedPayload = payload; isSignatureValid },
            notifyRequest = { events += "notify:${it.id}" },
            clearRequest = { events += "clear:$it" },
            notifyMissed = { events += "missed-notif:${it.id}" },
            onChanged = { events += "changed" },
            pauseReceptor = { events += "pause:$it" },
            auditRecord = { _, action, detail, outcome ->
                auditEntries += Triple(action, detail, outcome)
                events += "audit:${action.key}:$outcome"
            },
            recordMissedNotice = { r ->
                missedNotices += r.connectionId to r.act
                events += "missed-notice:${r.connectionId}"
            },
            markCallAsked = { events += "call-asked:$it" },
            decideSignIn = { _, approved, name, via, target, save ->
                decidedTargets += target
                if (!approved) null
                else Connection("c1", "client-1", name, "http://localhost", "grant", 0L, 0L, name = name, via = via).also {
                    save(it)
                    createdConnection = it
                }
            },
            saveAtSignIn = { _, mode, _, included -> events += "create:${mode.key}${included.joinToString("") { "+${it.key}" }}" },
            recordSignInExclusions = { _, _ -> events += "exclusions" },
            applySandboxModes = { events += "apply-modes" },
            startSignInSandbox = { _, mode -> events += "start-sandbox:${mode.key}" },
            findSignInOffer = { offer },
            findRetry = { retry },
            turnOnAtSignIn = { connection, turnedOn -> events += "turn-on:${connection.id}:${turnedOn.ability.key}" },
            signInChoices = { replaceable },
            existingConnectionNames = { emptySet() },
            receptorAddressHosts = { emptySet() },
            setAppRule = { pkg, rule ->
                appRules[pkg] = rule
                events += "set-app:$pkg"
            },
            blockSiteRule = { pattern ->
                blockedSites += pattern
                events += "block-site:${pattern.canonical}"
            },
        ),
    )

    protected fun pendingSignIn(id: String = "signin-1") = PendingAuthorization(
        id = id,
        clientId = "client-1",
        clientName = "Claude",
        redirectUri = "http://localhost/cb",
        createdAt = 1_000L,
        match = MatchNumber.build(testIds()),
        issuer = "http://localhost",
        path = SignInPath.ThisPhone,
    )

    protected suspend fun answerSignIn(
        id: String, target: SignInTarget, mode: AgentMode = AgentMode.AT_SIGN_IN, reconnect: Connection? = null, excluded: Set<AbilityId> = emptySet(),
    ) = coroutineScope {
        val approvals = buildApprovals(signInTimeoutMs = 500L)
        val pending = pendingSignIn(id).copy(reconnect = reconnect)
        val job = async { approvals.signIn(pending) }
        while (approvals.find(id) == null) delay(5)
        val request = approvals.find(id)
        assertTrue(approvals.answer(id, Approvals.Reply(true, mode = mode, signature = byteArrayOf(1), pickedNumber = pending.match.answer, target = target, excludedAbilities = excluded)))
        request.also { job.await() }
    }

    protected val setUpEvents get() = events.filter { it.startsWith("create:") || it == "exclusions" || it == "apply-modes" || it.startsWith("start-sandbox:") }

    protected fun keptAgent(id: String, name: String, mode: AgentMode) =
        OwnerPermissions.Agent(Connection(id, "client-0", "Claude", "http://localhost", "grant-$id", 0L, 0L, name = name), AgentRecord.build(mode))
}
