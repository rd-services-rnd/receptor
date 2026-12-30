package app.receptor.broker

import app.receptor.broker.agents.AgentPauses
import app.receptor.broker.agents.OwnerPermissions
import app.receptor.broker.approval.ApprovalHooks
import app.receptor.broker.approval.Approvals
import app.receptor.broker.approval.SignInOffer
import receptor.core.auth.hostedRef
import app.receptor.broker.approval.SignInRetry
import app.receptor.broker.apps.AppAccess
import app.receptor.broker.storage.Prefs
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import receptor.core.abilities.AbilityId
import receptor.core.audit.AuditAction
import receptor.core.auth.Connection
import receptor.core.auth.MatchNumber
import receptor.core.auth.PendingAuthorization
import receptor.core.auth.SignInOutcome
import receptor.core.auth.SignInPath
import receptor.core.auth.SignInTarget
import receptor.core.changes.ItemChangeKind
import receptor.core.cli.Description
import receptor.core.cli.Tier
import receptor.core.net.SitePattern
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.Answer
import receptor.core.policy.ConfirmRequest
import receptor.core.policy.RequestKind
import receptor.core.testIds
import receptor.core.wire.EgressAskOutcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApprovalsTest {
    private val events = mutableListOf<String>()
    private val auditEntries = mutableListOf<Triple<AuditAction, String, String>>()
    private val missedNotices = mutableListOf<Pair<String, String>>()
    private val appRules = mutableMapOf<String, Prefs.AppRule>()
    private val blockedSites = mutableListOf<SitePattern>()
    private var nextTokenCounter = 0
    private var nowCounter = 1_000L
    private var createdConnection: Connection? = null
    private var isSignatureValid = true
    private var verifiedPayload: ByteArray? = null
    private var replaceable = emptyList<OwnerPermissions.Agent>()
    private val decidedTargets = mutableListOf<SignInTarget>()
    private var offer: SignInOffer? = null
    private var retry: SignInRetry? = null

    private fun buildApprovals(
        signInTimeoutMs: Long = 30L,
        confirmTimeoutMs: Long = 30L,
    ): Approvals = Approvals(
        ApprovalHooks(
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

    private fun pendingSignIn(id: String = "signin-1") = PendingAuthorization(
        id = id,
        clientId = "client-1",
        clientName = "Claude",
        redirectUri = "http://localhost/cb",
        createdAt = 1_000L,
        match = MatchNumber.build(testIds()),
        issuer = "http://localhost",
        path = SignInPath.ThisPhone,
    )

    @Test fun `a named phone needs a signed decision even with the matching number`() = runBlocking {
        val approvals = buildApprovals(signInTimeoutMs = 1000L)
        val pending = pendingSignIn().copy(phoneName = "Pixel")
        val job = async { approvals.signIn(pending) }
        while (approvals.find(pending.id) == null) delay(5)
        assertEquals("Add Pixel to Claude?", approvals.find(pending.id)?.title)
        assertTrue(approvals.answer(pending.id, Approvals.Reply(true, pickedNumber = pending.match.answer)))
        job.await()
        assertEquals(null, createdConnection)
        assertEquals(listOf(SignInOutcome.REQUESTED.text, SignInOutcome.NO_VALID_FINGERPRINT.text), auditEntries.map { it.third })
    }

    @Test fun `signIn timeout is audited as no answer instead of declined`() = runBlocking {
        val approvals = buildApprovals(signInTimeoutMs = 20L)

        approvals.signIn(pendingSignIn("s-timeout"))

        assertEquals(SignInOutcome.NO_ANSWER.text, auditEntries.single().third)
        assertFalse(approvals.anyWaiting())
        assertEquals(Approvals.Ended.Outcome.RAN_OUT, approvals.ended("s-timeout")?.outcome)
    }

    @Test fun `signIn owner decline is audited as declined`() = runBlocking {
        val approvals = buildApprovals(signInTimeoutMs = 500L)
        val job = async { approvals.signIn(pendingSignIn("s-decline")) }
        while (approvals.find("s-decline") == null) delay(5)

        assertTrue(approvals.answer("s-decline", Approvals.Reply(false)))
        assertFalse(approvals.answer("s-decline", Approvals.Reply(false)))
        job.await()

        assertEquals(SignInOutcome.DECLINED.text, auditEntries.single().third)
    }

    @Test fun `signIn approval with matching number and valid signature audits approved`() = runBlocking {
        val approvals = buildApprovals(signInTimeoutMs = 500L)
        val pending = pendingSignIn("s-approve")
        val job = async { approvals.signIn(pending) }
        while (approvals.find("s-approve") == null) delay(5)

        assertTrue(
            approvals.answer(
                "s-approve",
                Approvals.Reply(true, mode = AgentMode.CAREFUL, signature = byteArrayOf(1, 2), pickedNumber = pending.match.answer),
            ),
        )
        job.await()

        assertNotNull(createdConnection)
        assertEquals(SignInOutcome.APPROVED.text, auditEntries.single().third)
        assertEquals(Approvals.Ended.Outcome.APPROVED, approvals.ended("s-approve")?.outcome)
    }

    @Test fun `an approved sign-in turns on what the first question needs, unless it was switched off or not signed`() = runBlocking {
        offer = SignInOffer(AbilityId.HEALTH, details = listOf("steps"))
        assertEquals("SIGN_IN Claude\nhealth ", answerSignIn("s-offer", SignInTarget.NewAgent)?.signedText())
        answerSignIn("s-without", SignInTarget.NewAgent, excluded = setOf(AbilityId.HEALTH))
        isSignatureValid = false
        answerSignIn("s-unsigned", SignInTarget.NewAgent)
        assertEquals(listOf("turn-on:c1:health"), events.filter { it.startsWith("turn-on") })
    }

    private suspend fun answerSignIn(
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

    private val setUpEvents get() = events.filter { it.startsWith("create:") || it == "exclusions" || it == "apply-modes" || it.startsWith("start-sandbox:") }

    private fun keptAgent(id: String, name: String, mode: AgentMode) =
        OwnerPermissions.Agent(Connection(id, "client-0", "Claude", "http://localhost", "grant-$id", 0L, 0L, name = name), AgentRecord.build(mode))

    @Test fun `a named reconnect shows the retained mode without recreating permissions or sandbox`() = runBlocking {
        val kept = keptAgent("old", "Work Claude", AgentMode.TRUSTED)
        replaceable = listOf(kept)
        val request = answerSignIn("reconnect", SignInTarget.Replace("old"), reconnect = kept.connection)
        assertEquals("Reconnect Work Claude · Trusted", request?.title)
        assertTrue(request?.isReconnect == true)
        assertEquals(emptyList(), setUpEvents)
    }

    @Test fun `trying again after a sign-in nobody collected asks for the same choices and saves the answer on the same agent`() = runBlocking {
        val kept = keptAgent("old", "Claude", AgentMode.READ_ONLY)
        replaceable = listOf(kept)
        retry = SignInRetry(kept, AgentMode.READ_ONLY, excluded = setOf(AbilityId.HEALTH), offer = SignInOffer(AbilityId.HEALTH))

        val request = answerSignIn("s-retry", SignInTarget.Replace("old"), mode = AgentMode.CAREFUL, reconnect = kept.connection)

        assertEquals("Connect Claude?", request?.title)
        assertEquals(false, request?.isReconnect)
        assertEquals("SIGN_IN Claude\nhealth \n${kept.connection.hostedRef()}", request?.signedText())
        assertEquals(listOf<SignInTarget>(SignInTarget.Replace("old")), decidedTargets)
        assertEquals(listOf("create:careful+health"), events.filter { it.startsWith("create:careful+") })
        assertEquals(listOf("turn-on:c1:health"), events.filter { it.startsWith("turn-on") })
    }

    @Test fun `a retry the owner didn't approve changes nothing`() = runBlocking {
        val kept = keptAgent("old", "Claude", AgentMode.READ_ONLY)
        replaceable = listOf(kept)
        retry = SignInRetry(kept, AgentMode.READ_ONLY)
        isSignatureValid = false

        answerSignIn("s-retry", SignInTarget.Replace("old"), reconnect = kept.connection)

        assertNull(createdConnection)
        assertEquals(emptyList(), setUpEvents)
    }

    @Test fun `replacing a signed-out agent records one sign-in as the kept agent and sets nothing up`() = runBlocking {
        replaceable = listOf(keptAgent("old", "Work Claude", AgentMode.TRUSTED), keptAgent("older", "Claude 2", AgentMode.CAREFUL))

        val request = answerSignIn("s-replace", SignInTarget.Replace("old"), mode = AgentMode.FULL_ACCESS)

        assertEquals(replaceable, request?.replaceable)
        assertEquals("Claude", request?.clientName)
        assertEquals(listOf<SignInTarget>(SignInTarget.Replace("old")), decidedTargets)
        assertEquals("Work Claude", createdConnection?.name)
        assertEquals(listOf(Triple(AuditAction.SIGNIN, "Work Claude (client-1) mode=trusted", SignInOutcome.APPROVED.text)), auditEntries)
        assertEquals(emptyList(), setUpEvents)
    }

    @Test fun `a replace target the request never offered declines the sign-in`() = runBlocking {
        replaceable = listOf(keptAgent("old", "Work Claude", AgentMode.TRUSTED))

        answerSignIn("s-unknown", SignInTarget.Replace("other"))

        assertNull(createdConnection)
        assertEquals(listOf<SignInTarget>(SignInTarget.NewAgent), decidedTargets)
        assertEquals(SignInOutcome.DECLINED.text, auditEntries.single().third)
        assertEquals(emptyList(), setUpEvents)
    }

    @Test fun `adding a new agent beside a signed-out one sets it up as before`() = runBlocking {
        replaceable = listOf(keptAgent("old", "Work Claude", AgentMode.TRUSTED))

        answerSignIn("s-new", SignInTarget.NewAgent, mode = AgentMode.CAREFUL)

        assertEquals(listOf<SignInTarget>(SignInTarget.NewAgent), decidedTargets)
        assertEquals(listOf(Triple(AuditAction.SIGNIN, "Claude (client-1) mode=careful", SignInOutcome.APPROVED.text)), auditEntries)
        assertEquals(listOf("create:careful", "exclusions", "apply-modes", "start-sandbox:careful"), setUpEvents)
    }

    @Test fun `a request says it leaves the phone only when it sends something`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 2_000L)
        suspend fun bandFor(description: Description): String? = coroutineScope {
            val job = async { approvals.confirm(ConfirmRequest("c1", "Agent", Tier.OUTBOUND, "act", null, RequestKind.OUTBOUND, description)) }
            while (approvals.pending().isEmpty()) delay(5)
            val request = approvals.pending().single()
            approvals.answer(request.id, Approvals.Reply(false))
            job.await()
            request.band
        }
        assertEquals("Leaves this phone", bandFor(Description("Send a text")))
        assertEquals(null, bandFor(Description("Add a contact", change = ItemChangeKind.ADD)))
        assertEquals("Can't be undone", bandFor(Description("Delete a contact", change = ItemChangeKind.DELETE)))
    }

    @Test fun `answer removes the request from pending immediately and rejects duplicates`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 500L)
        val req = ConfirmRequest("c1", "Claude", Tier.OUTBOUND, "send sms", null, RequestKind.OUTBOUND, Description("Send SMS"))
        val job = async { approvals.confirm(req) }
        while (approvals.pending().isEmpty()) delay(5)
        val id = approvals.pending().single().id

        assertTrue(approvals.answer(id, Approvals.Reply(false)))
        assertNull(approvals.find(id))
        assertEquals(emptyList(), approvals.pending())
        assertFalse(approvals.answer(id, Approvals.Reply(false)))
        assertEquals(Answer.DECLINED, job.await())
    }

    @Test fun `deleting an agent's connection ends its open request so the owner can no longer approve it`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 5_000L)
        val pauses = AgentPauses(
            findConnection = { null },
            listConnectionIds = { emptyList() },
            isPauseSaved = { false },
            writePauseIfConnected = { _, _ -> error("Deleting a connection saves no pause") },
            endCallsJobsAndApprovals = { approvals.endForPausedAgent(it.id) },
            sandboxes = { error("Deleting a connection stops no sandbox for a pause") },
            recordAndPublishChange = { _, _ -> error("Deleting a connection records no pause") },
        )
        val req = ConfirmRequest("c1", "Claude", Tier.OUTBOUND, "send sms", null, RequestKind.OUTBOUND, Description("Send SMS"))
        val job = async { approvals.confirm(req) }
        while (approvals.pending().isEmpty()) delay(5)
        val id = approvals.pending().single().id

        pauses.endForDeletedConnection(Connection("c1", "client-1", "Claude", "http://localhost", "grant", 0L, 0L))

        assertFalse(approvals.answer(id, Approvals.Reply(true, signature = byteArrayOf(1))))
        assertEquals(Answer.PAUSED, job.await())
    }

    @Test fun `confirm publishes changed after writing audit and missed notice`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 20L)
        val req = ConfirmRequest("c1", "Claude", Tier.OUTBOUND, "send sms", null, RequestKind.OUTBOUND, Description("Send SMS"))

        val answer = approvals.confirm(req)

        assertEquals(Answer.NO_ANSWER, answer)
        val auditIndex = events.indexOfLast { it.startsWith("audit:") }
        val missedIndex = events.indexOfLast { it.startsWith("missed-notice:") }
        val lastChangedIndex = events.indexOfLast { it == "changed" }
        assertTrue(auditIndex >= 0 && missedIndex > auditIndex && lastChangedIndex > missedIndex, events.toString())
    }

    @Test fun `workInApp saves only the choices the owner signed and ignores them on decline`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 2_000L)
        suspend fun answer(approved: Boolean, off: Set<AppAccess>): Answer = coroutineScope {
            val job = async { approvals.workInApp("c1", "Agent", "example.chat", "Chat", "tap", null, null) }
            while (approvals.pending().isEmpty()) delay(5)
            val request = approvals.pending().single()
            assertEquals(Approvals.Kind.WORK_IN_APP, request.kind)
            if (off.isNotEmpty()) assertFalse(request.payload().contentEquals(request.payload(off)))
            assertTrue(approvals.answer(request.id, Approvals.Reply(approved, signature = byteArrayOf(1), excludedAppAccess = off)))
            val result = job.await()
            assertTrue(request.payload(off).contentEquals(verifiedPayload))
            result
        }
        val choices = AppAccess.entries.fold(listOf(emptySet<AppAccess>())) { combinations, access ->
            combinations + combinations.map { it + access }
        }
        for (off in choices) {
            auditEntries.clear()
            assertEquals(Answer.APPROVED, answer(true, off))
            assertEquals(off.size, auditEntries.count { it.first == AuditAction.APP_ACCESS })
            val rule = appRules.getValue("example.chat")
            assertTrue(rule.allowed)
            assertEquals(AppAccess.READ !in off, rule.canRead)
            assertEquals(AppAccess.ACT !in off, rule.canAct)
            assertEquals(AppAccess.UNASKED !in off, rule.canActWithoutAsking)
        }
        auditEntries.clear()
        assertEquals(Answer.DECLINED, answer(false, AppAccess.entries.toSet()))
        assertEquals(listOf(AuditAction.APP_ALLOW), auditEntries.map { it.first })
        assertFalse(appRules.getValue("example.chat").allowed)
    }

    @Test fun `workInApp publishes changed after saving app rule and audit`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 500L)
        val job = async {
            approvals.workInApp("c1", "Claude", "com.example.app", "Example", "tap", Description("Tap"), null)
        }
        while (approvals.pending().isEmpty()) delay(5)
        val id = approvals.pending().single().id

        assertTrue(approvals.answer(id, Approvals.Reply(true, signature = byteArrayOf(9, 8))))
        val answer = job.await()

        assertEquals(Answer.APPROVED, answer)
        assertTrue(appRules.containsKey("com.example.app"))
        val setAppIndex = events.indexOfLast { it == "set-app:com.example.app" }
        val auditIndex = events.indexOfLast { it.startsWith("audit:app.allow:") }
        val lastChangedIndex = events.indexOfLast { it == "changed" }
        assertTrue(setAppIndex >= 0 && auditIndex > setAppIndex && lastChangedIndex > auditIndex, events.toString())
    }

    @Test fun `hidden characters show in the title, details, command and signed text`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 500L)
        val description = Description("Tap “\u202EOK”", listOf("To" to "Alex\nBank", "Message" to "one\ntwo\u200B"))
        val request = ConfirmRequest("c1", "Claude", Tier.OUTBOUND, "receptor x a\u202Eb", null, description = description)
        val job = async { approvals.confirm(request) }
        while (approvals.pending().isEmpty()) delay(5)
        val open = approvals.pending().single()

        assertEquals("Claude wants to tap “⟨U+202E⟩OK”", open.title)
        assertEquals(listOf("To" to "Alex⟨U+000A⟩Bank", "Message" to "one\ntwo⟨U+200B⟩"), open.description?.fields)
        assertEquals("receptor x a⟨U+202E⟩b", open.action)
        assertTrue(approvals.answer(open.id, Approvals.Reply(true, signature = byteArrayOf(1))))
        assertEquals(Answer.APPROVED, job.await())
        assertTrue(open.payload().contentEquals(verifiedPayload))
    }

    @Test fun `hidden characters show when an agent asks to work in an app or open a site`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 500L)
        val app = async { approvals.workInApp("c1", "Claude", "com.example.app", "Exam\u202Eple", "tap \u202Ea", Description("Tap \u202Ea"), null) }
        while (approvals.pending().isEmpty()) delay(5)
        val appRequest = approvals.pending().single()
        assertEquals("Exam⟨U+202E⟩ple", appRequest.appLabel)
        assertEquals("Tap ⟨U+202E⟩a", appRequest.description?.title)
        assertEquals("tap ⟨U+202E⟩a", appRequest.action)
        assertTrue(approvals.answer(appRequest.id, Approvals.Reply(false)))
        app.await()

        val pattern = SitePattern("example.com", isWildcard = false, port = null, isIpLiteral = false)
        val site = async { approvals.allowSite("c1", "Claude", pattern, "example.com", 443, "curl \u202Ea", null) { EgressAskOutcome.ALLOWED } }
        while (approvals.pending().isEmpty()) delay(5)
        val siteRequest = approvals.pending().single()
        assertEquals("curl ⟨U+202E⟩a", siteRequest.action)
        assertTrue(approvals.answer(siteRequest.id, Approvals.Reply(false)))
        site.await()
        Unit
    }

    @Test fun `a site request shows a port only when it is not a usual web port`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 500L)
        for ((port, shown) in listOf(443 to "example.com", 80 to "example.com", 8443 to "example.com:8443")) {
            val pattern = checkNotNull(SitePattern.forTarget("example.com", port))
            val site = async { approvals.allowSite("c1", "Claude", pattern, "example.com", port, "curl", null) { EgressAskOutcome.ALLOWED } }
            while (approvals.pending().isEmpty()) delay(5)
            val request = approvals.pending().single()
            assertEquals(listOf("Site" to shown), request.description?.fields)
            assertTrue(approvals.answer(request.id, Approvals.Reply(false)))
            site.await()
        }
    }

    @Test fun `allowSite publishes changed after blocking site`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 500L)
        val pattern = SitePattern("example.com", isWildcard = false, port = null, isIpLiteral = false)
        val job = async {
            approvals.allowSite("c1", "Claude", pattern, "example.com", 443, "curl", null) {
                EgressAskOutcome.ALLOWED
            }
        }
        while (approvals.pending().isEmpty()) delay(5)
        val id = approvals.pending().single().id

        assertTrue(approvals.answer(id, Approvals.Reply(false, blockSite = true)))
        val outcome = job.await()

        assertEquals(EgressAskOutcome.BLOCKED_LIST, outcome)
        assertEquals(listOf(pattern), blockedSites)
        val blockIndex = events.indexOfLast { it == "block-site:example.com" }
        val lastChangedIndex = events.indexOfLast { it == "changed" }
        assertTrue(blockIndex >= 0 && lastChangedIndex > blockIndex, events.toString())
    }

    @Test fun `ended keeps the newest fifty entries and evicts the oldest`() = runBlocking {
        val approvals = buildApprovals(confirmTimeoutMs = 500L)
        for (i in 1..60) {
            val job = async {
                approvals.workInApp("c1", "Claude", "com.example.$i", "App$i", "tap", null, null)
            }
            while (approvals.pending().isEmpty()) delay(1)
            val id = approvals.pending().single().id
            approvals.answer(id, Approvals.Reply(false))
            job.await()
        }

        for (i in 1..10) {
            assertNull(approvals.ended("tok$i"), "tok$i should have been evicted")
        }
        for (i in 11..60) {
            assertNotNull(approvals.ended("tok$i"), "tok$i should remain")
        }
    }
}
