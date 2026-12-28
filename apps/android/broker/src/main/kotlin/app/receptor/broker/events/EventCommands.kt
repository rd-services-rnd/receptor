package app.receptor.broker.events

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.risk.markSessionUntrustedAndWarn
import app.receptor.broker.notify.BrokerNotifications
import receptor.core.mcp.NoShell
import receptor.core.audit.AuditAction
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.Exit
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.Opt
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.cli.ArgumentParser
import receptor.core.cli.EventInput
import receptor.core.cli.TriggerInput
import receptor.core.abilities.AbilityId
import receptor.core.events.EventKind
import receptor.core.events.WebhookSite
import receptor.core.events.Webhooks
import app.receptor.broker.ui.clockAt
import app.receptor.broker.ui.getStringWithArgs

private suspend fun emitEvents(app: BrokerApp, call: Call, events: List<Events.Event>) {
    if (events.any { it.untrusted }) markSessionUntrustedAndWarn(app, call, "event text (notifications, messages)")
    call.emitList(events.map { it.toJson() })
}

private suspend fun writeLeftOut(app: BrokerApp, call: Call, type: String?, abilitiesOn: Set<AbilityId>) {
    val leftOut = EventKind.listLeftOut(type, abilitiesOn, app.features.listEventKinds()).map { Abilities.getName(it, app.features) }
    if (leftOut.isNotEmpty()) call.err("Left out: events from ${leftOut.joinToString(", ")} (off).")
}

private val MATCH = Opt("match", "KEY=VALUE", "only events where a field matches: key=value, key!=value or key~text (repeatable)")
private val TYPE = Opt("type", "TYPE", "only this event type or prefix, e.g. notification or sms.received")

class EventsList internal constructor(
    private val app: BrokerApp,
    private val journal: () -> EventJournal,
    private val listChosen: (connectionId: String) -> Set<AbilityId>,
) : Command() {
    constructor(app: BrokerApp) : this(app, { app.events }, { Abilities.listChosenForAgent(app, it) })

    override val arguments = ArgumentParser(EventInput::parseList)
    override val name = "events list"
    override val summary = "Events from the journal, oldest first (default: the last hour)"
    override val tier = Tier.READ
    override val listing = true
    override val options = listOf(TYPE, MATCH)
    override val details = "--since takes a sequence number (from an earlier event) or a time like 2h or 2026-10-14."

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val (after, since) = when (val start = input.start.getOrThrow()) {
            is EventInput.Start.Sequence -> start.after to 0L
            is EventInput.Start.Time -> 0L to start.since.toInstant(System::currentTimeMillis, java.time.ZoneId::systemDefault).toEpochMilli()
        }
        val limit = (call.limit ?: 500).coerceIn(1, 50_000)
        emitEvents(app, call, journal().list(call.caller.connectionId, after, since, input.type, input.filter.getOrThrow(), limit))
        writeLeftOut(app, call, input.type, listChosen(call.caller.connectionId))
        return Exit.OK
    }
}

class EventsWait internal constructor(
    private val app: BrokerApp,
    private val journal: () -> EventJournal,
    private val listChosen: (connectionId: String) -> Set<AbilityId>,
) : Command() {
    constructor(app: BrokerApp) : this(app, { app.events }, { Abilities.listChosenForAgent(app, it) })

    override val arguments = ArgumentParser(EventInput::parseWait)
    override val name = "events wait"
    override val summary = "Wait for the next matching event (long-poll)"
    override val tier = Tier.READ
    override val options = listOf(
        Opt("since", "SEQ", "only events after this sequence number (default: now)"),
        TYPE, MATCH,
        Opt("timeout", "SECONDS", "give up after this long (default 100, at most 3000); exits 124"),
        Opt("limit", "N", "return at most N events"),
    )
    override val details = "Prints the events, then 'next: --since N' on stderr for the following call."

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val after = when (val start = input.after.getOrThrow()) {
            EventInput.After.Latest -> journal().lastSeq()
            is EventInput.After.Sequence -> start.value
        }
        val timeoutMs = input.timeoutMs.getOrThrow()
        val found = journal().wait(call.caller.connectionId, after, input.type, input.filter.getOrThrow(), timeoutMs, (call.limit ?: 100).coerceIn(1, 10_000))
        writeLeftOut(app, call, input.type, listChosen(call.caller.connectionId))
        if (found.isEmpty()) {
            call.err("no events within ${timeoutMs / 1000} s; next: --since $after")
            return Exit.TIMEOUT
        }
        emitEvents(app, call, found)
        call.err("next: --since ${found.last().seq}")
        return Exit.OK
    }
}

class EventsTypes(private val app: BrokerApp) : Command() {
    override val name = "events types"
    override val summary = "Kinds of event the journal records, and what each needs"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        call.emitList(app.features.listEventKinds().map { buildJsonObject { put("type", it.type); put("needs", it.needs) } })
        call.err("Latest sequence number: ${app.events.lastSeq()}")
        return Exit.OK
    }
}

class TriggerAdd(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(TriggerInput::parse)
    override val name = "trigger add"
    override val summary = "Run a script or post a webhook when an event happens, or on a schedule"
    override val tier = Tier.ACT
    override val options = listOf(
        Opt("on", "TYPE|cron:EXPR", "event type or prefix (e.g. sms.received), or cron:'0 8 * * mon-fri'"),
        MATCH,
        Opt("run", "SCRIPT", "shell command to run as a job; the event is in \$RECEPTOR_EVENT (JSON)"),
        Opt("webhook", "URL", "https URL to post the event to, signed (Standard Webhooks)"),
        Opt("name", "NAME", "a name to refer to it by"),
        Opt("timeout", "SECONDS", "time limit for --run jobs (default 600)"),
    )
    override val details = """
        Scripts run on the phone even when no client is connected, as this connection.
        Webhooks send event data off the phone, so adding one asks the owner first (unless they turned that off in Asking and the site is one this connection may use).
        Examples:
          receptor trigger add --on sms.received --match text~parcel --run 'receptor events list --since 0 --limit 1 >> ~/parcels.log'
          receptor trigger add --on 'cron:0 7 * * *' --run '~/bin/morning.sh'
    """.trimIndent()

    override fun tierFor(call: Call): Tier = if (call.arguments(arguments).webhookHost != null) Tier.OUTBOUND else Tier.ACT

    private fun findWebhookSite(call: Call): WebhookSite? {
        val webhook = call.arguments(arguments).configuration.getOrNull()?.action as? TriggerInput.Action.Webhook ?: return null
        return app.triggers.checkWebhookSite(call.caller.connectionId, webhook.target)
    }

    override fun findShellNeed(call: Call): String? = NoShell.TRIGGER_RUN.takeIf { call.arguments(arguments).script != null }

    override val asks = true
    override fun outbound(call: Call) = if (call.arguments(arguments).webhookHost != null) receptor.core.cli.Outbound.WEBHOOKS else null

    override fun alwaysAsks(call: Call): Boolean = findWebhookSite(call) == WebhookSite.NeedsOwner

    override fun findRefusalBeforeAsking(call: Call): CommandFailure? {
        if (findWebhookSite(call) != WebhookSite.Blocked) return null
        val host = call.arguments(arguments).webhookHost
        return Reasons.fail(Reason.NEVER, "$host is a site ${app.prefs.ownerName} blocked.", "Don't look for another way to send there.")
    }

    override fun describe(call: Call): receptor.core.cli.Description {
        val input = call.arguments(arguments)
        val on = input.onText
        val run = input.script
        val whenText = Triggers.whenInWords(on, app::getStringWithArgs) { clockAt(app, it) }
        val whenValue = whenText.removePrefix("when ").removePrefix("When ")
        val host = input.webhookHost
        return if (host != null) receptor.core.cli.Description("Leave a trigger that sends events out",
            listOf("When" to whenValue, "To" to host), done = "Left a trigger: $whenText, it sends events to $host")
        else receptor.core.cli.Description("Leave a trigger", listOf("When" to whenValue, "It runs" to run.orEmpty()),
            done = "Left a trigger: $whenText, it runs a script")
    }

    override suspend fun run(call: Call): Int {
        val input = call.arguments(arguments)
        val config = input.configuration.getOrThrow()
        val on = input.onText
        val (cron, next) = when (val schedule = config.schedule) {
            is TriggerInput.Schedule.Event -> null to null
            is TriggerInput.Schedule.Scheduled -> schedule.expression to schedule.nextAt(System.currentTimeMillis(), java.time.ZoneId.systemDefault())
        }
        val filter = config.filters
        val secret = when (config.action) {
            is TriggerInput.Action.Run -> null
            is TriggerInput.Action.Webhook -> Webhooks.newSecret(app.fillRandomBytes)
        }
        val t = Triggers.Trigger(
            id = "t" + app.ids.short(), name = input.name ?: Triggers.whenInWords(on, app::getStringWithArgs) { clockAt(app, it) }.replaceFirstChar { it.uppercase() }.take(60),
            on = config.schedule.on, filter = filter, cron = cron, nextAt = next,
            action = config.action.kind, target = config.action.target, secret = secret,
            timeoutS = input.timeoutS.getOrThrow(),
            connectionId = call.caller.connectionId, created = System.currentTimeMillis(), lastRun = null, runs = 0,
            isOwnerApproved = input.webhookHost != null && call.isApprovedByOwner,
        )
        app.triggers.add(t)
        app.audit.record(call.caller.connectionId, AuditAction.TRIGGER_ADD, "${t.name}: on ${on} ${filter.joinToString(" ")} -> ${t.action} ${t.target}")
        call.extra["name"] = t.name
        if (config.action is TriggerInput.Action.Run) {
            val session = app.sessions.of(call.caller.connectionId)
            val warning = session.buildWarning(call.caller.clientName)?.let { "$it." }
            BrokerNotifications.triggerLeft(app, t.id, call.caller.clientName,
                "${Triggers.whenInWords(on, app::getStringWithArgs) { clockAt(app, it) }.replaceFirstChar { it.uppercase() }}, it runs a script.", config.action.target, warning)
        }
        app.changed()
        call.emit(Triggers.json(t))
        secret?.let { call.err("Webhook signing secret (shown once): $it") }
        return Exit.OK
    }
}

class TriggerList(private val app: BrokerApp) : Command() {
    override val name = "trigger list"
    override val summary = "Triggers on the phone"
    override val tier = Tier.METADATA
    override val listing = true

    override suspend fun run(call: Call): Int {
        call.emitList(app.triggers.list(call.caller.connectionId).map(Triggers::json))
        return Exit.OK
    }
}

class TriggerRemove(private val app: BrokerApp) : Command() {
    override val arguments = ArgumentParser(TriggerInput::parseRemove)
    override val name = "trigger remove"
    override val usage = "<id|name>"
    override val summary = "Delete a trigger"
    override val tier = Tier.METADATA

    override suspend fun run(call: Call): Int {
        val id = call.arguments(arguments).getOrThrow()
        val n = app.triggers.remove(call.caller.connectionId, id)
        if (n == 0) throw CommandFailure(Exit.FAILED, "no trigger '$id'")
        app.audit.record(call.caller.connectionId, AuditAction.TRIGGER_REMOVE, id)
        call.out("removed $n")
        return Exit.OK
    }
}
