package receptor.core.audit

import receptor.core.ReceptorJson
import receptor.core.audit.AuditEntries.build
import receptor.core.audit.AuditEntries.cmd
import receptor.core.audit.AuditEntries.exec
import receptor.core.policy.Redact
import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncedEntryTest {
    private val off = SyncedAbilities(emptySet())
    private fun convert(entry: AuditEntry, abilities: SyncedAbilities = off) = SyncedEntry.toSyncedEntry(entry, abilities) {}
    private fun withDetail(entry: AuditEntry, detail: String) =
        SyncedEntry.WithDetail(entry.seq, entry.ts, entry.action, entry.actor, detail, entry.outcome)

    @Test fun `runtime fetch arguments stay out of stored and synced activity`() {
        val store = MemoryAuditStore()
        val log = AuditLog(store, receptor.core.Clock { 1 })
        log.recordFromRuntime("agent", "exec", """{"call":"a","cmd":"receptor files fetch https://example.org/private"}""", "started")
        val stored = store.recent(1).single()
        val expected = """{"call":"a","cmd":"receptor files fetch"}"""
        assertEquals(expected, stored.detail)
        assertEquals(expected, detailOf(stored))
    }

    @Test fun `app PIN and unlock entries give the action and time only, always`() {
        val actions = listOf("app_pin.saved", "app_pin.forgotten", "app_pin.no_pad", "app_pin.used",
            "unlock.pin_saved", "unlock.pin_forgotten", "unlock.failed", "unlock.asked", "unlock.swipe", "unlock.no_pad")
        actions.forEachIndexed { i, action ->
            val entry = build(i + 1L, action, "Banking 739154 [Emergency call, 1, 2, 3]")
            assertEquals(SyncedEntry.ActionAndTime(entry.seq, entry.ts, action), convert(entry), action)
            assertEquals(SyncedEntry.ActionAndTime(entry.seq, entry.ts, action), convert(entry, SyncedAbilities(RiskyAbilityId.entries.toSet())), action)
        }
    }

    @Test fun `settings, connection and access entries give action, time, connection and detail`() {
        val actions = listOf("mode.set", "risk.on", "risk.off", "risk.used", "asking.on", "asking.off",
            "app.allow", "app.access", "app.remove", "denylist.add", "denylist.remove", "connection.rename",
            "revoke", "disconnect.all", "access.pause", "access.resume",
            "agent.pause", "agent.resume", "remote.pause", "remote.pause_agent", "remote.revoke", "remote.disconnect_all", "signin.ended")
        actions.forEachIndexed { i, action ->
            val entry = build(i + 1L, action, "Claude: Read only to Trusted", actor = "owner")
            assertEquals(withDetail(entry, "Claude: Read only to Trusted"), convert(entry), action)
        }
    }

    @Test fun `screen type gives the command with the typed text replaced by its length`() {
        val entry = cmd(1, "receptor screen type 'my secret words' --into Message")
        assertEquals(withDetail(entry, "receptor screen type [15 characters]"), convert(entry))
    }

    @Test fun `screen type and screen pin give action, time and connection only while passwords, pass codes or read codes is on`() {
        val entries = listOf(cmd(1, "receptor screen type 'my secret words' --into Message"), cmd(2, "receptor screen pin"))
        SyncedAbilities.HIDE_COMMAND_DETAIL.forEach { id ->
            entries.forEach { e -> assertEquals(connectionOnly(e), convert(e, SyncedAbilities(setOf(id))), "${e.detail} with $id") }
        }
    }

    @Test fun `screen type keeps only the length and append, never the text, a field label, a wait or a field id`() {
        assertEquals("receptor screen type [5 characters]", detailOf(cmd(1, "receptor screen type e12 hello")))
        assertEquals("receptor screen type [7 characters] --append", detailOf(cmd(1, "receptor screen type --id=e12 --append 'a b c d'")))
        assertEquals("receptor screen type [9 characters]", detailOf(cmd(1, "receptor screen type --into='Pass word' --wait 2s -- --x 12345")))
        assertEquals("receptor screen type [5 characters]", detailOf(cmd(1, "receptor screen type --json --fields a,b --into Name hello")))
    }

    @Test fun `screen type never leaves a code from its field label`() {
        val entry = cmd(1, "receptor screen type 739154 --into 'Enter verification code 739154'")
        assertEquals("receptor screen type [6 characters]", detailOf(entry))
        assertFalse("739154" in ReceptorJson.encodeToString(SyncedEntry.serializer(), convert(entry)))
    }

    @Test fun `a screen type line that cannot be read with certainty gives action, time and connection only`() {
        listOf(
            "receptor screen type 'unclosed 4821",
            "receptor screen type --unknown 4821 --into Name",
            "receptor screen type --into",
            "receptor screen type --into Name",
        ).forEachIndexed { i, line ->
            val entry = cmd(i + 1L, line)
            assertEquals(connectionOnly(entry), convert(entry), line)
        }
    }

    @Test fun `a command entry whose stored detail is unreadable gives action, time and connection only`() {
        listOf(AuditAction.CMD.key, AuditAction.RUNTIME_EXEC.key, AuditAction.SMS_SEND.key).forEachIndexed { i, action ->
            val entry = build(i + 1L, action, """{"line":"receptor notif reply k1 'hi'" """)
            assertEquals(connectionOnly(entry), convert(entry), action)
        }
    }

    @Test fun `screen pin gives the command name only`() {
        assertEquals("receptor screen pin", detailOf(cmd(1, "receptor screen pin 739154 --json")))
    }

    @Test fun `other commands, sms send and shell lines give the detail with codes hidden`() {
        val command = cmd(1, "receptor notif reply k1 'your code is 482913'")
        assertEquals(withDetail(command, Redact.hideCodes(command.detail)), convert(command))
        assertFalse("482913" in detailOf(command))
        val sms = build(2, "sms.send", "Sam: Your verification code is 739154")
        assertEquals("Sam: Your verification code is ${Redact.MARK}", detailOf(sms))
        val exec = build(3, "runtime.exec", """{"call":"c1","cmd":"echo login code 553311"}""", outcome = "exit 0")
        assertEquals("""{"call":"c1","cmd":"echo login code ${Redact.MARK}"}""", detailOf(exec))
    }

    @Test fun `codes are hidden whatever the app's own show-codes setting is`() {
        val before = Redact.showCodes
        Redact.showCodes = { true }
        try {
            assertFalse("739154" in detailOf(build(1, "sms.send", "Your code is 739154")))
        } finally {
            Redact.showCodes = before
        }
    }

    @Test fun `while passwords, pass codes or read codes is on, command entries give action, time and connection only`() {
        val entries = listOf(cmd(1, "receptor sms send x 'hello'"), build(2, "sms.send", "hello"), build(3, "runtime.exec", "{}"))
        listOf(RiskyAbilityId.PASSWORDS, RiskyAbilityId.PASS_CODES, RiskyAbilityId.READ_CODES).forEach { id ->
            entries.forEach { e ->
                assertEquals(SyncedEntry.WithConnection(e.seq, e.ts, e.action, e.actor), convert(e, SyncedAbilities(setOf(id))), "${e.action} with $id")
            }
        }
        val others = SyncedAbilities(RiskyAbilityId.entries.toSet() - SyncedAbilities.HIDE_COMMAND_DETAIL)
        entries.forEach { e -> assertTrue(convert(e, others) is SyncedEntry.WithDetail, e.action) }
    }

    @Test fun `a shell or batch line that types text gives action, time and connection only`() {
        val batch = cmd(1, "receptor batch 'screen type hunter2 --into Name; screen tap --text OK'")
        assertEquals(connectionOnly(batch), convert(batch))
        val exec = build(2, "runtime.exec", """{"cmd":"receptor  screen   type hunter2 --into Name"}""")
        assertEquals(connectionOnly(exec), convert(exec))
    }

    @Test fun `a line that could type or pass a PIN, however it is written, gives no typed text and no detail`() {
        val lines = listOf(
            "receptor batch <<'EOF'\nscreen type hunter2 --into Name\nEOF",
            "receptor batch <<'EOF'\nscreen pin\nEOF",
            "receptor\tscreen type hunter2 --into Name",
            "receptor screen\ttype hunter2 --into Name",
            "receptor screen \t pin",
            "receptor 'screen' 'type' hunter2 --into Name",
            "receptor screen \"type\" hunter2 --into Name",
            "receptor screen \"pin\"",
            "receptor scr''een ty\"\"pe hunter2 --into Name",
            "receptor scr\\een ty\\pe hunter2 --into Name",
            "printf 'screen\\ntype hunter2 --into Name' | receptor batch",
            "cd /tmp; receptor screen type hunter2 --into Name",
            "echo hunter2 | receptor screen type --into Name",
            "true && receptor screen type hunter2 --into Name",
            "receptor SCREEN Type hunter2 --into Name",
        )
        lines.forEachIndexed { i, line ->
            val shell = exec(2L * i + 1, line)
            assertEquals(connectionOnly(shell), convert(shell), line)
            val command = convert(cmd(2L * i + 2, line))
            assertFalse("hunter2" in ReceptorJson.encodeToString(SyncedEntry.serializer(), command), line)
            assertTrue(command is SyncedEntry.WithConnection || (command as SyncedEntry.WithDetail).detail.matches(LENGTH_ONLY), line)
        }
    }

    @Test fun `a shell line that mentions a private command, or was shortened, gives no detail to the dashboard`() {
        listOf(
            "receptor files fetch https://relay.example/f && ls",
            "receptor notif 'post' --text private | cat",
            "receptor batch 'cam photo --out private.jpg'",
        ).forEachIndexed { i, line ->
            val entry = exec(i + 1L, line)
            assertEquals(connectionOnly(entry), convert(entry), line)
        }
        val log = AuditLog(MemoryAuditStore(), receptor.core.Clock { 1 })
        val shortened = log.recordFromRuntime("agent", "exec", exec(9, "echo " + "x".repeat(5_000)).detail, "started")
        assertEquals(connectionOnly(shortened), convert(shortened))
    }

    @Test fun `an action the list does not name gives the action and time only`() {
        listOf("signin", "trigger.add", "a.later.action", "cmdx").forEachIndexed { i, action ->
            val entry = build(i + 1L, action, "anything 739154")
            assertEquals(SyncedEntry.ActionAndTime(entry.seq, entry.ts, action), convert(entry), action)
        }
    }

    @Test fun `a gateway sign-in entry gives the action and time only, so the account never reaches the dashboard`() {
        val account = "owner@example.com"
        for ((i, outcome) in listOf("ok", "declined").withIndex()) {
            val entry = build(i + 1L, AuditAction.GATEWAY_SIGN_IN.key, account, actor = "owner", outcome = outcome)
            val synced = convert(entry, SyncedAbilities(RiskyAbilityId.entries.toSet()))
            assertEquals(SyncedEntry.ActionAndTime(entry.seq, entry.ts, "gateway.sign_in"), synced, outcome)
            assertEquals(SyncedEntry.ActionAndTime(entry.seq, entry.ts, "gateway.sign_in"), convert(entry), outcome)
            assertFalse(account in ReceptorJson.encodeToString(SyncedEntry.serializer(), synced), outcome)
        }
        assertEquals(SyncShare.ACTION_AND_TIME, SyncShare.find(AuditAction.GATEWAY_SIGN_IN.key))
        assertTrue(SyncShare.entries.none { AuditAction.GATEWAY_SIGN_IN in it.actions })
    }

    @Test fun `no saved PIN or code comes out of a PIN, typing or code entry`() {
        val pin = "739154"
        val pinEntries = SyncShare.ACTION_AND_TIME.actions.map { build(1, it.key, "Banking $pin") } + listOf(
            cmd(2, "receptor screen type $pin --into PIN"),
            cmd(3, "receptor screen type --into PIN -- $pin"),
            cmd(4, "receptor screen pin $pin"),
            build(5, "later.action", pin),
        )
        val codeEntries = SyncShare.COMMAND.actions.map { build(6, it.key, "your code is $pin") } +
            cmd(7, "receptor notif reply k1 'code: $pin'") +
            build(8, "runtime.exec", """{"cmd":"echo login code $pin"}""")
        val leaks = (pinEntries + codeEntries)
            .flatMap { listOf(convert(it), convert(it, SyncedAbilities(setOf(RiskyAbilityId.PASSWORDS)))) }
            .map { ReceptorJson.encodeToString(SyncedEntry.serializer(), it) }
            .filter { pin in it }
        assertEquals(emptyList(), leaks)
    }

    @Test fun `the wire shape names each kind`() {
        assertEquals("""{"type":"time","seq":1,"ts":1000,"action":"unlock.failed"}""",
            ReceptorJson.encodeToString(SyncedEntry.serializer(), convert(build(1, "unlock.failed"))))
        assertEquals("""{"type":"connection","seq":2,"ts":2000,"action":"sms.send","connection":"conn-1"}""",
            ReceptorJson.encodeToString(SyncedEntry.serializer(), convert(build(2, "sms.send", "hi"), SyncedAbilities(setOf(RiskyAbilityId.READ_CODES)))))
        assertEquals("""{"type":"detail","seq":3,"ts":3000,"action":"revoke","connection":"owner","detail":"Claude","outcome":"ok"}""",
            ReceptorJson.encodeToString(SyncedEntry.serializer(), convert(build(3, "revoke", "Claude", actor = "owner"))))
    }

    private companion object {
        val LENGTH_ONLY = Regex("""receptor screen (type \[\d+ characters]|pin)""")
    }

    private fun connectionOnly(entry: AuditEntry) = SyncedEntry.WithConnection(entry.seq, entry.ts, entry.action, entry.actor)

    private fun detailOf(entry: AuditEntry): String = (convert(entry) as SyncedEntry.WithDetail).detail
}
