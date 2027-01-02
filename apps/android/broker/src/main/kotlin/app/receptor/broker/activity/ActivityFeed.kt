package app.receptor.broker.activity

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.ui.getStringWithArgs
import app.receptor.broker.ui.secondsWords
import receptor.core.audit.AuditActor
import receptor.core.audit.ExecAuditDetail
import receptor.core.apps.AppLabels.Fallback
import receptor.core.abilities.AbilitySwitch
import receptor.core.audit.AuditAction
import receptor.core.audit.CommandAuditDetail
import receptor.core.cli.Reason
import receptor.core.net.EgressBlockReason
import receptor.core.net.SitePattern
import receptor.core.audit.StoredAuditDetail
import receptor.core.audit.AuditEntry
import receptor.core.activity.ActivityPaging
import receptor.core.Exit
import receptor.core.toAndList

private const val CAMERA_COMMAND = "receptor cam photo"

class ActivityFeed(private val app: BrokerApp) {
    private val ownerAndReceptorLines = OwnerAndReceptorLines(app)

    enum class Kind { READ, ACTED, LEFT, ASKED, REFUSED, JOB, SHELL, COMMAND, YOU, RECEPTOR }

    data class Step(val sentence: String, val command: String, val ok: Boolean, val reason: String?, val seq: Long = 0)

    sealed interface Refusal {
        data class Known(val reason: Reason) : Refusal
        data object Unknown : Refusal

        companion object {
            fun find(key: String?): Refusal? = key?.let { Reason.find(it)?.let(::Known) ?: Unknown }
        }
    }

    data class Line(
        val kind: Kind,
        val at: Long,
        val actor: String,
        val who: String,
        val sentence: String,
        val second: String? = null,
        val refusal: Refusal? = null,
        val ability: Abilities.Ability? = null,
        val command: String? = null,
        val exit: String? = null,
        val seq: Long = 0,
        val steps: List<Step> = emptyList(),
        val durationMs: Long? = null,
        val worthALook: Boolean = false,
        val acted: Boolean = false,
        val count: Int = 1,
        val pendingRequestId: String? = null,
        val undoId: String? = null,
        val undoUntil: Long? = null,
        val callId: String? = null,
        val isPlainExec: Boolean = false,
        val blockingAbilitySwitch: AbilitySwitch? = null,
        val blockedSite: SitePattern? = null,
        val blockedSiteReason: EgressBlockReason? = null,
    ) {
        val hasFailedExit: Boolean get() = exit != null && exit != ExecAuditDetail.buildExitOutcome(Exit.OK)
    }

    private val PAST = mapOf("Opened" to "open", "Tapped" to "tap", "Typed" to "type", "Sent" to "send", "Read" to "read",
        "Took" to "take", "Made" to "make", "Called" to "call", "Added" to "add", "Deleted" to "delete", "Left" to "leave",
        "Cleared" to "clear", "Snoozed" to "snooze", "Pressed" to "press", "Scrolled" to "scroll", "Swiped" to "swipe", "Closed" to "close")

    private val READS = mapOf(
        "status" to R.string.feed_read_status, "screen app" to R.string.feed_read_screen_app,
        "screen wait-for" to R.string.feed_read_screen_wait_for, "screen find" to R.string.feed_read_screen_find,
        "help" to R.string.feed_read_help, "skill" to R.string.feed_read_skill,
        "perms" to R.string.feed_read_perms, "update status" to R.string.feed_read_update_status, "update check" to R.string.feed_read_update_check,
        "app list" to R.string.feed_read_app_list, "events list" to R.string.feed_read_events_list, "events wait" to R.string.feed_read_events_wait,
        "events types" to R.string.feed_read_events_types, "trigger list" to R.string.feed_read_trigger_list, "audit" to R.string.feed_read_audit,
        "job" to R.string.feed_read_job, "files" to R.string.feed_read_files, "tel" to R.string.feed_read_tel,
        "photos subjects" to R.string.feed_read_photos_subjects,
        "sensor" to R.string.feed_read_sensor, "usage" to R.string.feed_read_usage, "loc" to R.string.feed_read_loc,
    )

    private val HOUSEKEEPING = listOf("receptor batch", "receptor status", "receptor help", "receptor guide")

    class Page(val lines: List<Line>, val hasMoreRows: Boolean)

    fun lines(limit: Int = ActivityPaging.ROWS_PER_READ): List<Line> = readPage(limit).lines

    fun readPage(limit: Int): Page {
        val recent = app.audit.recent(limit)
        return Page(buildLines(recent.reversed()), ActivityPaging.hasMoreRows(recent.size, limit))
    }

    private fun buildLines(entries: List<AuditEntry>): List<Line> {
        val names = app.auth.connections().associate { it.id to it.name }
        fun who(actor: String) = when (actor) {
            AuditActor.OWNER -> app.getString(R.string.feed_you)
            AuditActor.SYSTEM -> app.getString(R.string.feed_receptor)
            else -> names[actor] ?: app.getString(R.string.feed_connection_gone)
        }
        val out = mutableListOf<Line>()
        class OpenCall(val start: AuditEntry, val cmd: String, val steps: MutableList<Pair<AuditEntry, StoredAuditDetail>> = mutableListOf())
        val calls = LinkedHashMap<String, OpenCall>()
        for (e in entries) {
            val json = StoredAuditDetail.parse(e.detail) { BrokerLog.recordFailure(it) }
            fun s(k: String) = json.findPrimitiveContent(k)
            when {
                e.action == AuditAction.RUNTIME_EXEC.key -> {
                    val call = s(ExecAuditDetail.CALL) ?: continue
                    if (e.outcome == ExecAuditDetail.STARTED) calls[call] = OpenCall(e, s(ExecAuditDetail.COMMAND).orEmpty())
                    else {
                        val c = calls.remove(call)
                        if (ExecAuditDetail.isJobStarted(e.outcome)) {
                            out += Line(Kind.SHELL, e.ts, e.actor, who(e.actor), app.getString(R.string.feed_started_job), command = s(ExecAuditDetail.COMMAND), seq = e.seq)
                        } else if (c != null) out += callLines(c.start, e, c.cmd, c.steps, who(e.actor))
                    }
                }
                e.action == AuditAction.CMD.key -> {
                    val call = s("call")
                    val open = call?.let { calls[it] }
                    if (open != null) open.steps += e to json
                    else out += cmdLine(e, json, who(e.actor))
                }
                e.action == AuditAction.NET_REACHED.key -> NetActivityLines.reached(app, e, who(e.actor))?.let { out += it }
                e.action == AuditAction.NET_BLOCKED.key -> NetActivityLines.blocked(app, e, who(e.actor))?.let { out += it }
                e.action == AuditAction.FILES_DOWNLOAD.key || e.action == AuditAction.FILES_UPLOAD.key ->
                    FileTransferLines.find(e, who(e.actor), app::getStringWithArgs)?.let { out += it }
                e.action == AuditAction.RUNTIME_VIEW.key -> Unit
                AuditAction.isFromRuntime(e.action) -> Unit
                e.actor == AuditActor.OWNER -> ownerAndReceptorLines.ownerLine(e, json, names)?.let { out += it }
                e.actor == AuditActor.SYSTEM || e.action == AuditAction.UPDATE_DONE.key -> ownerAndReceptorLines.systemLine(e, who(AuditActor.SYSTEM))?.let { out += it }
            }
        }
        calls.values.forEach { c -> out += callLines(c.start, null, c.cmd, c.steps, who(c.start.actor)) }
        val waiting = app.approvals.pending().map { r ->
            Line(Kind.ASKED, r.createdAt, r.connectionId.ifEmpty { AuditActor.OWNER }, r.who, app.getString(R.string.feed_asked_to, r.act.replaceFirstChar { it.lowercase() }),
                app.getString(R.string.feed_waiting_for_you),
                worthALook = true, pendingRequestId = r.id)
        }
        val updates = out.filter { it.actor == "system" && it.sentence.startsWith(app.getString(R.string.feed_updated_to, "")) }.map { it.at }
        val (camera, other) = (out + waiting).partition { it.command == CAMERA_COMMAND }
        return (merge(other) + camera).filterNot { l ->
            l.command.orEmpty().startsWith("receptor update install") && l.kind != Kind.ASKED && l.exit == "exit 0" && updates.any { it >= l.at }
        }.sortedWith(compareByDescending<Line> { it.at }.thenByDescending { it.seq })
    }

    private fun merge(all: List<Line>): List<Line> {
        val drop = HashSet<Line>()
        val replace = HashMap<Line, Line>()
        val extra = mutableListOf<Line>()
        val approved = app.getString(R.string.feed_you_approved)
        for (asked in all.filter { it.kind == Kind.ASKED && it.callId != null && it.second == approved }) {
            val done = all.filter { it.kind != Kind.ASKED && it.kind != Kind.JOB && it.callId == asked.callId && it !in drop }
            if (done.size < 2 || done.any { it.exit != "exit 0" }) continue
            drop += asked; drop += done
            val same = done.map { it.sentence }.distinct()
            extra += done.first().copy(
                sentence = if (same.size == 1) many(same[0], done.size) else app.getString(R.string.feed_did_things, done.size.toString()),
                second = approved, kind = Kind.JOB, at = done.maxOf { it.at },
                steps = done.map { Step(it.sentence, it.command.orEmpty(), true, it.second, it.seq) }, command = asked.command,
            )
        }
        for (asked in all.filter { it.kind == Kind.ASKED && it.command != null && it.pendingRequestId == null && it !in drop }) {
            val cmd = all.firstOrNull { l ->
                l !== asked && l.actor == asked.actor && l.command == asked.command && l.kind != Kind.ASKED &&
                    l.at >= asked.at - 5_000 && l.at - asked.at < 5 * 60_000 && l !in drop && l !in replace
            } ?: all.firstOrNull { l -> l.kind == Kind.JOB && l.actor == asked.actor &&
                ((asked.callId != null && l.callId == asked.callId) || l.steps.any { s -> s.command == asked.command }) }
            if (cmd == null) continue
            if (cmd.kind == Kind.JOB) {
                if (asked.second == approved && cmd.steps.isNotEmpty() && cmd.steps.all { it.ok }) {
                    drop += asked; replace[cmd] = cmd.copy(second = approved)
                }
                continue
            }
            when (asked.second) {
                approved -> { drop += asked; replace[cmd] = cmd.copy(second = cmd.second ?: approved) }
                else -> { drop += cmd; replace[asked] = asked.copy(seq = maxOf(asked.seq, cmd.seq)) }
            }
        }
        return all.filter { it !in drop }.map { replace[it] ?: it } + extra
    }

    fun lastAgentLine(): Line? = findAgentStatus(lines(80))

    private fun cmdLine(e: AuditEntry, json: StoredAuditDetail, who: String): Line {
        fun s(k: String) = json.findPrimitiveContent(k)
        val line = s("line") ?: e.detail
        val ok = e.outcome == "exit 0"
        val refusal = Refusal.find(s("reason"))
        val ability = Abilities.find(s("ability"), app.features)
        val message = s("msg")
        val blockingAbilitySwitch = AbilitySwitch.find(s(CommandAuditDetail.BLOCKING_ABILITY_SWITCH))
        val kind = when {
            refusal != null || !ok -> Kind.REFUSED
            s("kind") == "left" -> Kind.LEFT
            s("kind") == "acted" -> Kind.ACTED
            else -> Kind.READ
        }
        val done = s("done")
        val cmdName = line.removePrefix("receptor ").substringBefore(" --").split(' ').take(2).joinToString(" ")
        val sentence = when {
            refusal != null -> app.getString(R.string.feed_couldnt, s("verb") ?: app.getString(R.string.feed_run_command))
            !ok && s("verb") != null -> app.getString(R.string.feed_couldnt, s("verb"))
            !ok && done != null -> app.getString(R.string.feed_couldnt, failedVerb(done))
            done != null -> done
            else -> (READS[cmdName] ?: READS[cmdName.substringBefore(' ')])?.let(app::getString)
                ?: app.getString(R.string.feed_ran)
        }
        val second = when {
            blockingAbilitySwitch != null && ability != null -> app.getString(R.string.common_agent_cant_use, who, app.getString(ability.title))
            refusal != null -> ownerWords(refusal, message)
            !ok -> message?.let(::withoutPackages)?.replaceFirstChar { it.uppercase() } ?: app.getString(R.string.feed_it_failed)
            else -> null
        }
        val stored = s("undo")?.let { app.health.undo(it) }
        val undo = stored?.takeIf { !it.undone && it.until > System.currentTimeMillis() && it.possible }
        val canBePutBack = when {
            undo != null -> app.getString(if (undo.kind == "deleted") R.string.feed_can_be_put_back_until else R.string.feed_can_be_undone_until,
                java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(java.util.Date(undo.until)))
            stored != null && !stored.possible -> app.getString(if (stored.kind == "deleted") R.string.feed_cant_be_put_back else R.string.feed_cant_be_undone)
            else -> null
        }
        return Line(kind, e.ts, e.actor, who, sentence, second ?: canBePutBack, refusal = refusal, ability = ability, command = line,
            exit = e.outcome, seq = e.seq, worthALook = refusal != null || !ok || kind == Kind.LEFT,
            acted = kind == Kind.ACTED && ok, undoId = undo?.id, undoUntil = undo?.until, callId = s("call"),
            blockingAbilitySwitch = blockingAbilitySwitch)
    }

    private fun callLines(start: AuditEntry, end: AuditEntry?, cmd: String, steps: List<Pair<AuditEntry, StoredAuditDetail>>, who: String): List<Line> {
        val duration = end?.let { it.ts - start.ts }
        val exit = end?.outcome
        if (steps.isEmpty()) {
            val ran = PlainExec.toPlainExec(cmd)
            return listOf(Line(ran.kind, start.ts, start.actor, who, app.getString(ran.ranOnce), command = cmd, exit = exit, seq = start.seq, isPlainExec = true,
                durationMs = duration, worthALook = exit != null && exit != "exit 0"))
        }
        val lines = steps.map { (e, j) -> cmdLine(e, j, who) }
        val sentences = lines.filter { l -> HOUSEKEEPING.none { l.command.orEmpty().startsWith(it) } }.ifEmpty { lines }
        if (sentences.size <= 3 || sentences.any { it.command == CAMERA_COMMAND }) return sentences
        val failedAt = lines.indexOfFirst { it.exit != "exit 0" }
        val failure = lines.getOrNull(failedAt)
        val app = steps.mapNotNull { (_, j) -> j.findPrimitiveContent("app") }.distinct().singleOrNull()
        val how = when {
            end == null -> this.app.getString(R.string.feed_running)
            failedAt < 0 -> this.app.getString(R.string.feed_all_done)
            else -> failure?.second?.let { this.app.getString(R.string.feed_stopped_at_step_because, (failedAt + 1).toString(), it.replaceFirstChar { c -> c.lowercase() }) }
                ?: this.app.getString(R.string.feed_stopped_at_step, (failedAt + 1).toString())
        }
        val howLong = duration?.takeIf { it >= 1_000 }?.let { this.app.getString(R.string.feed_with_duration, how, this.app.secondsWords(it)) } ?: how
        val undoable = lines.filter { it.undoId != null }.singleOrNull()
        val same = sentences.map { it.sentence }.distinct()
        val kinds = sentences.mapNotNull { l -> l.ability?.name }.distinct()
        val summary = when {
            same.size == 1 && failedAt < 0 -> many(same[0], sentences.size)
            app != null -> this.app.getString(R.string.feed_ran_job_in_app, lines.size.toString(), app)
            kinds.isNotEmpty() && kinds.size <= 3 -> this.app.getString(R.string.feed_ran_job_kinds, lines.size.toString(), kinds.map { it.lowercase() }.toAndList())
            else -> this.app.getString(R.string.feed_ran_job, lines.size.toString())
        }
        return listOf(Line(Kind.JOB, start.ts, start.actor, who, summary,
            howLong, refusal = failure?.refusal, ability = failure?.ability, command = cmd, exit = exit, seq = start.seq,
            durationMs = duration, callId = lines.firstNotNullOfOrNull { it.callId },
            steps = lines.map { Step(it.sentence, it.command.orEmpty(), it.exit == "exit 0", it.second, it.seq) },
            worthALook = failedAt >= 0 || lines.any { it.worthALook }, acted = lines.any { it.acted },
            undoId = undoable?.undoId, undoUntil = undoable?.undoUntil, blockingAbilitySwitch = failure?.blockingAbilitySwitch).let { l ->
                if (undoable != null && failedAt < 0) l.copy(second = undoable.second) else l
            })
    }

    private fun many(sentence: String, n: Int): String {
        val m = Regex("^(\\w+) an? (\\w+)(.*)$").find(sentence) ?: return app.getString(R.string.feed_repeated, sentence, n.toString())
        val (verb, noun, rest) = m.destructured
        return "$verb $n ${if (noun.endsWith("s")) noun + "es" else noun + "s"}$rest"
    }

    private fun failedVerb(done: String): String {
        val first = done.substringBefore(' ')
        val verb = PAST[first] ?: first.removeSuffix("ed").lowercase()
        return verb + done.removePrefix(first)
    }

    private fun withoutPackages(text: String): String =
        Regex("\\b[a-z][a-z0-9_]*(\\.[a-z0-9_]+){2,}\\b").replace(text) { m ->
            app.labels.readOrUsePackageName(m.value, Fallback.HEALTH_CONNECT).takeUnless { it == m.value } ?: app.getString(R.string.feed_the_app)
        }

    private fun ownerWords(refusal: Refusal, msg: String?): String =
        toRefusalOwnerText(refusal, msg, app::getStringWithArgs)
}

internal fun findAgentStatus(lines: List<ActivityFeed.Line>): ActivityFeed.Line? {
    val agents = lines.filterNot { it.actor == AuditActor.OWNER || it.actor == AuditActor.SYSTEM }
    return agents.firstOrNull { it.pendingRequestId != null } ?: agents.firstOrNull()
}
