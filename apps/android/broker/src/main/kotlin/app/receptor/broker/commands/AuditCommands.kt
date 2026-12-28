package app.receptor.broker.commands

import app.receptor.broker.BrokerApp
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.audit.AuditEntry
import receptor.core.cli.ArgumentParser
import receptor.core.cli.AuditInput
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.Tier
import java.time.Instant

class AuditList(private val listRecent: (limit: Int, connectionId: String) -> List<AuditEntry>) : Command() {
    constructor(app: BrokerApp) : this({ limit, connectionId -> app.audit.recent(limit, connectionId) })

    override val arguments = ArgumentParser(AuditInput::parse)
    override val name = "audit list"
    override val summary = "Recent audit entries, newest first"
    override val tier = Tier.METADATA
    override val listing = true

    override suspend fun run(call: Call): Int {
        call.arguments(arguments).getOrThrow()
        val limit = (call.limit ?: 50).coerceIn(1, 1000)
        val entries = listRecent(limit, call.caller.connectionId)
        call.emitList(entries.map { e ->
            buildJsonObject {
                put("seq", e.seq)
                put("time", Instant.ofEpochMilli(e.ts).toString())
                put("actor", e.actor)
                put("action", e.action)
                put("outcome", e.outcome)
                put("detail", e.detail)
            }
        })
        return Exit.OK
    }
}

class AuditVerify(private val app: BrokerApp) : Command() {
    override val name = "audit verify"
    override val summary = "Check that Activity's record hasn't been altered"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        val v = app.audit.verify()
        call.emit(buildJsonObject {
            put("ok", v.ok)
            put("entries", v.entries)
            v.firstBadSeq?.let { put("first_bad_seq", it) }
        })
        return if (v.ok) Exit.OK else Exit.FAILED
    }
}
