package app.receptor.broker

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.modules.DiscoveredPackage
import app.receptor.broker.modules.DiscoveredService
import app.receptor.broker.modules.ModuleClient
import app.receptor.broker.modules.ModuleEndpoint
import app.receptor.broker.modules.ModuleLink
import app.receptor.broker.modules.ModulePacket
import app.receptor.broker.modules.ModuleTransaction
import app.receptor.broker.phone.ContentQuery
import app.receptor.broker.phone.SmsSend
import app.receptor.broker.phone.TextsAccess
import app.receptor.broker.phone.TextsContent
import app.receptor.broker.phone.TextsJournal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.audit.AuditAction
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.cli.Call
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Io
import receptor.core.cli.Outbound
import receptor.core.cli.StdinLimit
import receptor.core.events.EventKind
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.files.PathKindResult
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleInterface.Standard
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.texts.TextsCall
import receptor.core.modules.texts.TextsEvent
import receptor.core.modules.texts.TextsRefusal
import receptor.core.modules.texts.TextsReply
import receptor.core.modules.texts.TextsRequest
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.Policy
import receptor.core.policy.RecentCodes
import receptor.core.policy.Redact
import receptor.core.policy.RequestKind
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.prefs.StoredPerson
import java.io.OutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TextsCommandRoutingTest {
    @Test fun `sms send asks and audits before reporting one submission`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(Exit.OK, fixture.dispatch("sms", "send", "Sam", "Meet at noon"))
            assertEquals(listOf("+61000000000" to "Meet at noon"), fixture.sends.map { it.to to it.body })
            assertEquals(listOf(RequestKind.OUTBOUND), fixture.requests)
            assertEquals(listOf("ask", "submit", "audit"), fixture.steps)
            val entry = fixture.audit.recent(1).single()
            assertEquals(AuditAction.SMS_SEND.key, entry.action)
            assertEquals("sent", entry.outcome)
            assertEquals("sent to Sam\n", fixture.io.stdout.toString())
        }
    }

    @Test fun `declining or attempting to relay a recent code stops before submission`() = runBlocking {
        Fixture().use { fixture ->
            fixture.answer = Answer.DECLINED
            assertEquals(Exit.DENIED, fixture.dispatch("sms", "send", "Sam", "Meet at noon"))
            fixture.answer = Answer.APPROVED
            fixture.recentCodes.see("Your verification code is 867530")
            assertEquals(Exit.DENIED, fixture.dispatch("sms", "send", "Sam", "867530"))
            assertTrue(fixture.sends.isEmpty())
            assertEquals(AuditAction.SMS_REFUSED.key, fixture.audit.recent(1).single().action)
        }
    }

    @Test fun `content query asks the provider for the requested columns and redacts codes`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--projection=body,date", "--limit=1", "--json"))
            assertEquals(listOf("body", "date"), fixture.queries.single().projection)
            assertEquals(1, fixture.queries.single().limit)
            assertEquals("{\"body\":\"Your verification code is [code hidden]\",\"date\":123}\n", fixture.io.stdout.toString())
            assertTrue(fixture.sessions.of("agent").tainted)
        }
    }

    @Test fun `a lowered row limit is said on stderr and leaves the rows as they are`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--projection=body,date", "--limit=500", "--json"))

            assertEquals(100, fixture.queries.first().limit)
            assertEquals("Note: text queries return at most 100 rows.\n", fixture.io.stderr.toString())
            assertEquals("{\"body\":\"Your verification code is [code hidden]\",\"date\":123}\n", fixture.io.stdout.toString())
        }
    }

    @Test fun `rows left out of a text query are said on stderr`() = runBlocking {
        Fixture().use { fixture ->
            fixture.matchingRows = 3

            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--projection=body,date", "--where=date > ?", "--arg=5", "--json"))

            assertEquals(
                "Note: some rows were left out because the result was too big. " +
                    "Ask for fewer columns with --projection, or narrow --where.\n",
                fixture.io.stderr.toString())
            assertEquals(1, fixture.io.stdout.lines().count { it.isNotEmpty() })
            val count = fixture.queries.last()
            assertEquals(listOf("_id"), count.projection)
            assertEquals("date > ?" to listOf("5"), count.selection to count.selectionArgs)
        }
    }

    @Test fun `a complete text query says nothing on stderr`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--projection=body,date", "--limit=100", "--json"))

            assertEquals("", fixture.io.stderr.toString())
        }
    }

    @Test fun `a row count that fails leaves the rows and records why it is unknown`() = runBlocking {
        Fixture().use { fixture ->
            fixture.matchingRows = null

            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--projection=body,date", "--json"))

            assertEquals("", fixture.io.stderr.toString())
            assertEquals(1, fixture.io.stdout.lines().count { it.isNotEmpty() })
            assertEquals(listOf("Text row count unavailable"), fixture.failures)
        }
    }

    @Test fun `a sort order reaches the module with the query`() = runBlocking {
        Fixture().use { fixture ->
            fixture.matchingRows = 3

            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--projection=body,date", "--sort=date DESC, _id", "--json"))

            assertEquals(listOf("date DESC, _id", null), fixture.queries.map { it.sortOrder })
        }
    }

    @Test fun `a text query without a sort order sends none`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--projection=body", "--json"))

            assertEquals(listOf(null, null), fixture.queries.map { it.sortOrder })
        }
    }

    @Test fun `a filter or order on message words, or an order that is not column names, is refused before the module`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(listOf(Exit.USAGE, Exit.USAGE), listOf("--where=body LIKE '4%'", "--sort=date, BODY").map { fixture.dispatch("content", "query", "content://sms/inbox", it) }.also { fixture.io.stderr.clear() })
            for (sort in listOf("date; drop table sms", "(select 1)", "date DESC,", "date COLLATE NOCASE")) {
                fixture.io.stderr.clear()
                assertEquals(Exit.USAGE, fixture.dispatch("content", "query", "content://sms/inbox", "--sort=$sort"), sort)
                assertEquals("receptor content query: The Texts module could not use those arguments.\n", fixture.io.stderr.toString(), sort)
            }
            assertTrue(fixture.queries.isEmpty())
            assertEquals(List(4) { "Invalid text content query" }, fixture.failures)
        }
    }

    @Test fun `a text query with no projection returns every column the base app returned before modules`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/inbox", "--json"))

            assertEquals(listOf(
                "_id", "thread_id", "address", "person", "date", "date_sent", "protocol", "read", "status", "type",
                "reply_path_present", "subject", "body", "service_center", "locked", "sub_id", "error_code", "creator", "seen",
            ), fixture.queries.first().projection)
            val row = Json.parseToJsonElement(fixture.io.stdout.toString().trim()).jsonObject
            assertEquals(19, row.size)
            assertEquals("5", row.getValue("creator").jsonPrimitive.content)
            assertEquals(5L, row.getValue("sub_id").jsonPrimitive.long)
            assertEquals(5L, row.getValue("protocol").jsonPrimitive.long)
            assertEquals(123L, row.getValue("date").jsonPrimitive.long)
        }
    }

    @Test fun `the conversations uri returns its own columns`() = runBlocking {
        Fixture().use { fixture ->
            assertEquals(Exit.OK, fixture.dispatch("content", "query", "content://sms/conversations", "--json"))

            assertEquals(listOf("thread_id", "msg_count", "snippet"), fixture.queries.first().projection)
            val row = Json.parseToJsonElement(fixture.io.stdout.toString().trim()).jsonObject
            assertEquals(5L, row.getValue("msg_count").jsonPrimitive.long)
            assertEquals("5", row.getValue("snippet").jsonPrimitive.content)
        }
    }

    @Test fun `received text is recorded as untrusted with its sender, text and time`() = runBlocking {
        Fixture().use { fixture ->
            val journal = mutableListOf<app.receptor.broker.events.Events.Event>()
            TextsJournal.watch(fixture.client, fixture.recentCodes) { kind, data, untrusted ->
                journal += app.receptor.broker.events.Events.Event(1, 123, kind.type, null, data, untrusted, null)
            }
            val json = TextsEvent.TEXT_RECEIVED.encode(TextsEvent.Received("Example", "Your verification code is 867530", 123))
            val callback = checkNotNull(fixture.onText)
            callback(json)
            val event = journal.single()
            assertEquals(EventKind.SMS_RECEIVED.type, event.type)
            assertTrue(event.untrusted)
            assertEquals(setOf("from", "text", "sent"), event.data.keys)
            assertEquals("Your verification code is ${Redact.MARK}", event.data.getValue("text").jsonPrimitive.content)
            assertEquals("1970-01-01T00:00:00.123Z", event.data.getValue("sent").jsonPrimitive.content)
            assertTrue(fixture.recentCodes.leaks("867530"))
            fixture.hasProvider = false
            fixture.client.onModulesChanged()
            callback(json)
            assertEquals(1, journal.size)
        }
    }

    @Test fun `the base registry still refuses texts without a provider`() = runBlocking {
        val commands = BrokerCommands.registry(BrokerApp(), { Features.BASE }) { null }
        val io = RecordingIo()
        val caller = Caller("agent", "Agent", "")
        assertEquals(Exit.USAGE, commands.dispatch(listOf("sms", "send", "Sam", "Hi"), caller, io))
        assertEquals(Exit.USAGE, commands.dispatch(listOf("sms", "allowed"), caller, io))
        val content = CommandRegistry({}, { null }).apply { add(ContentQuery(BrokerApp())) }
        assertEquals(Exit.UNAVAILABLE, content.dispatch(listOf("content", "query", "content://sms/inbox"), caller, io))
        assertFalse(commands.overview().lineSequence().any { it.trimStart().startsWith("sms ") })
    }

    @Test fun `sms send without the module's SMS permission is ability-off and records no send`() = runBlocking {
        Fixture().use { fixture ->
            fixture.permissions -= TextsAccess.SEND_PERMISSIONS.toSet()

            assertEquals(Exit.DENIED, fixture.dispatch("sms", "send", "Sam", "Meet at noon"))

            assertEquals(
                "receptor sms send: ability-off: Android hasn't given Receptor access to sending texts.\n" +
                    "hint: Owner can allow it in Receptor, under Abilities.\n",
                fixture.io.stderr.toString())
            assertTrue(fixture.sends.isEmpty())
            assertEquals(emptyList(), fixture.audit.recent(10).map { it.action })
        }
    }

    @Test fun `a text query without the module's SMS permission is ability-off and reads nothing`() = runBlocking {
        Fixture().use { fixture ->
            fixture.permissions -= TextsAccess.READ_PERMISSIONS.toSet()

            assertEquals(Exit.DENIED, fixture.dispatch("content", "query", "content://sms/inbox"))

            assertEquals(
                "receptor content query: ability-off: Android hasn't given Receptor access to text messages.\n" +
                    "hint: Owner can allow it in Receptor, under Abilities.\n",
                fixture.io.stderr.toString())
            assertTrue(fixture.queries.isEmpty())
            assertFalse(fixture.sessions.of("agent").tainted)
        }
    }

    @Test fun `a send that never reached the module is recorded as failed`() = runBlocking {
        val blockers = listOf<Fixture.() -> Unit>(
            { isBindable = false },
            { isCurrent = false },
            { endpoint = Companion.buildEndpoint(ModuleAbility.Tier.READ) },
        )
        for (block in blockers) Fixture().use { fixture ->
            fixture.block()

            assertEquals(Exit.UNAVAILABLE, fixture.dispatch("sms", "send", "Sam", "Meet at noon"))

            assertTrue(fixture.sends.isEmpty())
            assertEquals("failed", fixture.audit.recent(1).single().outcome)
            assertFalse("may have been sent" in fixture.io.stderr)
        }
    }

    @Test fun `a send whose connection ends after it reached the module is recorded with no confirmation`() = runBlocking {
        Fixture().use { fixture ->
            fixture.doesConnectionEndMidCall = true

            assertEquals(Exit.UNAVAILABLE, fixture.dispatch("sms", "send", "Sam", "Meet at noon"))

            assertEquals(1, fixture.sends.size)
            assertEquals("no confirmation", fixture.audit.recent(1).single().outcome)
            assertEquals(
                "receptor sms send: unavailable: The Texts module is unavailable. The text may have been sent.\n" +
                    "hint: Check content://sms/sent before you send it again.\n",
                fixture.io.stderr.toString())
        }
    }

    @Test fun `a send that ran out of time in the module warns that it may have been sent`() = runBlocking {
        Fixture().use { fixture ->
            fixture.sendRefusal = TextsRefusal.TIMEOUT

            assertEquals(Exit.TIMEOUT, fixture.dispatch("sms", "send", "Sam", "Meet at noon"))

            assertEquals(
                "receptor sms send: The Texts module ran out of time. The text may have been sent.\n" +
                    "hint: Check content://sms/sent before you send it again.\n",
                fixture.io.stderr.toString())
        }
    }

    @Test fun `a send the module refused outright does not warn that it may have been sent`() = runBlocking {
        Fixture().use { fixture ->
            fixture.sendRefusal = TextsRefusal.FAILED

            assertEquals(Exit.FAILED, fixture.dispatch("sms", "send", "Sam", "Meet at noon"))

            assertEquals("receptor sms send: failed: The Texts module could not complete the request.\n", fixture.io.stderr.toString())
            assertEquals("failed", fixture.audit.recent(1).single().outcome)
        }
    }

    private class Fixture : AutoCloseable {
        private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        var endpoint = buildEndpoint()
        private val clock = Clock { 0L }
        val audit = AuditLog(MemoryAuditStore(), clock)
        val recentCodes = RecentCodes(clock)
        val sessions = Sessions(clock)
        val io = RecordingIo()
        val sends = mutableListOf<TextsRequest.Send>()
        val queries = mutableListOf<TextsRequest.Query>()
        val requests = mutableListOf<RequestKind>()
        val steps = mutableListOf<String>()
        var answer = Answer.APPROVED
        var onText: ((String) -> Unit)? = null
        var hasProvider = true
        val permissions = TextsAccess.READ_PERMISSIONS.toMutableSet().apply { addAll(TextsAccess.SEND_PERMISSIONS) }
        var isBindable = true
        var isCurrent = true
        var doesConnectionEndMidCall = false
        var matchingRows: Int? = 1
        var sendRefusal: TextsRefusal? = null
        val failures = mutableListOf<String>()
        private val access by lazy {
            TextsAccess(scope, { endpoint }, { permission, _ -> permission in permissions }, { client }, { error("Unexpected watch") })
        }

        val client = ModuleClient(scope, { endpoint.takeIf { provider -> hasProvider && provider.standard == it } }, { isCurrent },
            { provider ->
                assertEquals(Standard.TEXTS, provider.standard)
                if (!isBindable) null else object : ModuleLink {
                    override val ended = CompletableDeferred<Unit>()
                    override suspend fun transact(request: ModuleTransaction): ModulePacket {
                        val packet = accept(request)
                        if (!doesConnectionEndMidCall) return packet
                        ended.complete(Unit)
                        awaitCancellation()
                    }
                    override fun close() { ended.complete(Unit) }
                }
            }, {})

        private val policy = Policy({
            requests += it.kind
            steps += "ask"
            answer
        }, sessions, object : Settings {
            override val ownerName = "Owner"
            override fun findAgent(connectionId: String) = AgentMode.TRUSTED.settings.copy(asking = setOf(Outbound.TEXTS))
            override fun isAgentPaused(connectionId: String) = false
            override fun ability(call: Call) = null
            override fun sentUnasked(call: Call, kind: Outbound) = error("Unexpected unasked send")
        }, clock)

        private val commands = CommandRegistry({}, policy).apply {
            add(SmsSend(
                { value -> StoredPerson("Sam", "+61000000000").takeIf { value == it.name || value == it.number } },
                { "Owner" }, { it }, recentCodes::leaks, { false }, { _, _ -> error("Unexpected code relay") },
                { actor, action, detail, outcome -> steps += "audit"; audit.record(actor, action, detail, outcome) },
                { access.requireSendAccess("Owner") },
                { request, onDispatch -> client.call(TextsCall.SEND, request, onDispatch) },
            ))
            add(ContentQuery(
                { Features(setOf(Feature.TEXT_MESSAGES)) }, { access.requireReadAccess("Owner") },
                { input, limit -> TextsContent.query(client, input, limit, failures::add) },
                { _, _ -> error("Unexpected Android provider") },
                { call, what -> sessions.markUntrusted(call.caller.connectionId, what) }, { false },
            ))
        }

        suspend fun dispatch(vararg argv: String): Int = commands.dispatch(argv.toList(), Caller("agent", "Agent", ""), io)

        private fun accept(request: ModuleTransaction): ModulePacket {
            val result = when (request.code) {
                TextsCall.SEND.code -> {
                    assertEquals(listOf("ask"), steps)
                    steps += "submit"
                    sends += TextsCall.SEND.parseRequest(request.json)
                    sendRefusal?.let { return ModulePacket(ModuleProtocol.REFUSED, it.encode()) }
                    TextsCall.SEND.encodeReply(TextsReply.Empty)
                }
                TextsCall.QUERY.code -> {
                    val query = TextsCall.QUERY.parseRequest(request.json)
                    queries += query
                    val rows = if (query.projection == listOf("_id")) {
                        List(matchingRows ?: return ModulePacket(ModuleProtocol.REFUSED, TextsRefusal.BUSY.encode())) { mapOf("_id" to "$it") }
                    } else listOf(query.projection.associateWith { column -> sampleCells[column] ?: "5" })
                    TextsCall.QUERY.encodeReply(TextsReply.Rows(rows))
                }
                TextsCall.WATCH.code -> {
                    assertEquals(TextsRequest.Empty, TextsCall.WATCH.parseRequest(request.json))
                    assertEquals(TextsEvent.TEXT_RECEIVED.code, request.callbackEvent?.code)
                    onText = request.onEvent
                    TextsCall.WATCH.encodeReply(TextsReply.Empty)
                }
                else -> error("Unexpected Texts call")
            }
            return ModulePacket(ModuleProtocol.ACCEPTED, result)
        }

        override fun close() { scope.cancel() }
    }

    private class RecordingIo : Io {
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        override val clock = Clock { 0L }
        override val cwd: String? = null
        override val home: String? = null
        override suspend fun out(text: String) { stdout.append(text) }
        override suspend fun err(text: String) { stderr.append(text) }
        override suspend fun stdin(): ByteArray = error("Unexpected input")
        override suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long = error("Unexpected input")
        override suspend fun readPathKind(path: String): PathKindResult = error("Unexpected file lookup")
        override suspend fun writeFile(path: String, data: ByteArray): String = error("Unexpected file")
    }

    companion object {
        private val sampleCells = mapOf("body" to "Your verification code is 867530", "date" to "123")

        internal fun buildEndpoint(tier: ModuleAbility.Tier = ModuleAbility.Tier.OUTBOUND): ModuleEndpoint {
            val pkg = "example.texts"
            val pins = setOf("0".repeat(64))
            return ModuleEndpoint(Standard.TEXTS, DiscoveredService(pkg, true, ModuleProtocol.BIND_PERMISSION, 1, "$pkg.Service"),
                DiscoveredPackage(pkg, "Texts", pins, emptyList(), false, 1, 1), pins, tier)
        }
    }
}
