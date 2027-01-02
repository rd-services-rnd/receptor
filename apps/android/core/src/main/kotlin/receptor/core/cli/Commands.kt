package receptor.core.cli

import receptor.core.prefs.OwnerName

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Exit
import receptor.core.abilities.AbilitySwitch
import receptor.core.changes.ItemChangeKind
import receptor.core.features.Feature
import receptor.core.features.Features
import receptor.core.ReceptorJson
import receptor.core.files.PathKindResult
import java.io.OutputStream

enum class Tier(val level: Int, val label: String) {
    METADATA(0, "metadata"),
    READ(1, "read"),
    ACT(2, "act locally"),
    OUTBOUND(3, "outbound or irreversible"),
}

class UsageException(message: String) : Exception(message)

class CommandFailure(
    val code: Int,
    message: String,
    val refusal: Reason? = null,
    val hint: String? = null,
    val blockingAbilitySwitch: AbilitySwitch? = null,
    val mayHaveHappened: Boolean = false,
) : Exception(message) {
    val reason: String? get() = refusal?.key
}

class IoFailure(val code: Int, override val message: String) : Exception(message)

enum class Reason(val key: String, val exit: Int) {
    DECLINED("declined", Exit.DENIED),
    NO_ANSWER("no-answer", Exit.RETRY_LATER),
    ASKING_PAUSED("asking-paused", Exit.RETRY_LATER),
    BUSY("busy", Exit.RETRY_LATER),
    READ_ONLY("read-only", Exit.DENIED),
    APP_NOT_ALLOWED("app-not-allowed", Exit.DENIED),
    ABILITY_OFF("ability-off", Exit.DENIED),
    NOT_IN_PEOPLE("not-in-people", Exit.DENIED),
    HIDDEN("hidden", Exit.DENIED),
    NEVER("never", Exit.DENIED),
    NOT_FOUND("not-found", Exit.FAILED),
    AMBIGUOUS("ambiguous", Exit.FAILED),
    PAUSED("paused", Exit.UNAVAILABLE),
    UNAVAILABLE("unavailable", Exit.UNAVAILABLE),
    FAILED("failed", Exit.FAILED),
    LOCKED("locked", Exit.DENIED),
    NO_PIN("no-pin", Exit.DENIED),
    NOT_PASSWORD_FIELD("not-password-field", Exit.DENIED),
    NO_SHELL("no-shell", Exit.DENIED),
    NO_SANDBOX("no-sandbox", Exit.UNAVAILABLE),
    SANDBOX_FULL("sandbox-full", Exit.UNAVAILABLE),
    ;

    companion object {
        fun find(key: String?): Reason? = entries.firstOrNull { it.key == key }
    }
}

object Reasons {
    fun fail(reason: Reason, message: String, hint: String? = null, blockingAbilitySwitch: AbilitySwitch? = null) =
        CommandFailure(reason.exit, message, reason, hint, blockingAbilitySwitch)
}

enum class Outbound(val key: String, val noun: String, val label: String, val unaskedAction: String, val feature: Feature? = null) {
    TEXTS("texts", "texts", "Texts to People", "sends texts", Feature.TEXT_MESSAGES),
    CALLS("calls", "calls", "Calls to People", "makes calls"),
    ANSWERS("answers", "answers", "Answers to notifications", "replies to notifications"),
    SHARES("shares", "shared files", "Files shared by link", "shares files"),
    WEBHOOKS("webhooks", "trigger events", "Triggers that send events out", "sends events out by trigger"),
    CHANGES("changes", "changes to contacts and events", "Changes to contacts and events", "changes contacts and events"),
    ;
}

data class Description(
    val title: String,
    val fields: List<Pair<String, String>> = emptyList(),
    val done: String? = null,
    val app: String? = null,
    val change: ItemChangeKind? = null,
)

data class Opt(val name: String, val value: String?, val help: String)

data class Caller(
    val connectionId: String,
    val clientName: String,
    val grant: String,
    val callId: String = "",
    val preApproved: MutableSet<String>? = null,
    val signInId: String = receptor.core.sha256B64Url(grant),
)

interface Io {
    val clock: receptor.core.Clock
    suspend fun out(text: String)
    suspend fun err(text: String)

    suspend fun stdin(): ByteArray

    suspend fun copyStdin(to: OutputStream, limit: StdinLimit): Long

    suspend fun writeNewFile(path: String, input: java.io.InputStream) {
        throw IoFailure(Exit.UNAVAILABLE, "File delivery is unavailable")
    }

    suspend fun writePhoto(path: String, data: ByteArray, commit: (() -> Unit) -> Unit): String {
        throw IoFailure(Exit.UNAVAILABLE, "Camera file delivery is unavailable")
    }

    suspend fun writeFile(path: String, data: ByteArray): String

    suspend fun readPathKind(path: String): PathKindResult

    val cwd: String?
    val home: String?
}


abstract class Command {
    abstract val name: String
    abstract val summary: String
    abstract val tier: Tier
    open val usage: String = ""
    open val options: List<Opt> = emptyList()
    open val arguments: ArgumentParser<*>? = null
    open val listing: Boolean = false
    open val details: String = ""
    open val feature: Feature? = null

    abstract suspend fun run(call: Call): Int

    open fun tierFor(call: Call): Tier = tier

    open fun outbound(call: Call): Outbound? = null

    open fun alwaysAsks(call: Call): Boolean = false

    open fun findRefusalBeforeAsking(call: Call): CommandFailure? = null

    open fun findApprovedState(call: Call): String? = null

    open fun findShellNeed(call: Call): String? = null

    open fun isMessagingAct(call: Call): Boolean = false

    open suspend fun check(call: Call) {}

    open fun recordRefusal(call: Call, failure: CommandFailure) {}

    open fun describe(call: Call): Description? = null

    open val asks: Boolean get() = tier == Tier.OUTBOUND

    fun allOptions(): List<Opt> = buildAllOptions(options, listing, asks)

    fun help(): String = buildString {
        append("receptor $name")
        if (usage.isNotEmpty()) append(" $usage")
        append(" [options]\n\n").append(summary).append(if (asks) " (asks)\n" else "\n")
        if (details.isNotEmpty()) append('\n').append(details.trimEnd()).append('\n')
        append("\nOptions:\n")
        allOptions().forEach { o ->
            val left = "--${o.name}" + (o.value?.let { " $it" } ?: "")
            append("  ").append(if (left.length < 22) left.padEnd(22) else "$left\n" + " ".repeat(24)).append(o.help).append('\n')
        }
    }

    companion object {
        fun buildAllOptions(options: List<Opt>, listing: Boolean, asks: Boolean): List<Opt> = buildList {
            addAll(options)
            if (listing) {
                add(Opt("limit", "N", "show at most N items"))
                add(Opt("since", "WHEN", "only items since a time (2026-10-14, 2h, 30m) or sequence number"))
                add(Opt("out", "PATH", "write the results to this file"))
            }
            if (asks) add(Opt("why", "TEXT", "one line shown to the owner as your reason, if they're asked"))
            add(Opt("fields", "a,b", "only these fields"))
            add(Opt("json", null, "JSON Lines output"))
            add(Opt("help", null, "show this help"))
        }
    }
}

fun interface Gate {
    fun findEarlyRefusal(call: Call): CommandFailure? = null

    suspend fun admit(call: Call): CommandFailure?
}

data class Group(val name: String, val summary: String)

class CommandRegistry(
    private val recordInputFailure: (String) -> Unit,
    private val gate: Gate,
    private val getFeatures: () -> Features,
) {
    constructor(recordInputFailure: (String) -> Unit, gate: Gate) : this(recordInputFailure, gate, { Features(Feature.entries.toSet()) })

    private val registered = mutableListOf<Command>()
    private val groups = mutableListOf<Group>()

    fun group(name: String, summary: String) { groups += Group(name, summary) }
    fun add(command: Command) { registered += command }

    fun commands(): List<Command> {
        val features = getFeatures()
        return registered.filter { features.has(it.feature) }
    }

    fun match(argv: List<String>): Pair<Command, List<String>>? {
        val match = commands().filter { c ->
            val words = c.name.split(' ')
            argv.size >= words.size && argv.subList(0, words.size) == words
        }.maxByOrNull { it.name.split(' ').size } ?: return null
        return match to argv.drop(match.name.split(' ').size)
    }

    suspend fun dispatch(argv: List<String>, caller: Caller, io: Io, onResult: (suspend (Call, Int, CommandFailure?) -> Unit)? = null): Int {
        if (argv.isEmpty() || argv.first() in HELP_WORDS) return printHelp(argv.dropWhile { it in HELP_WORDS }, caller, io)
        val (match, rest) = match(argv) ?: return answerWithoutCommand(argv, io)
        val args = try {
            Args.parse(rest, match.allOptions())
        } catch (e: UsageException) {
            recordInputFailure("Command arguments failed")
            io.err("receptor ${match.name}: ${e.message}\nRun 'receptor ${match.name} --help'.\n")
            return Exit.USAGE
        }
        if (args.flag("help")) { io.out(match.help()); return Exit.OK }
        val call = Call(match, args, caller, io, rest, recordInputFailure)
        var failure: CommandFailure? = null
        var mayHaveHappened = true
        fun refuse(error: CommandFailure): Nothing {
            match.recordRefusal(call, error)
            throw error
        }
        val code = try {
            gate.findEarlyRefusal(call)?.let(::refuse)
            match.check(call)
            suspend fun execute(): Int {
                val refusal = try {
                    gate.admit(call)
                } catch (failure: CommandFailure) {
                    failure
                }
                refusal?.let(::refuse)
                return match.run(call)
            }
            if (match is CamPhoto) match.withDeadline(call, ::execute) else execute()
        } catch (e: UsageException) {
            mayHaveHappened = false
            recordInputFailure("Command arguments failed")
            io.err("receptor ${match.name}: ${e.message}\nRun 'receptor ${match.name} --help'.\n")
            Exit.USAGE
        } catch (e: CommandFailure) {
            recordInputFailure("Command refused")
            failure = e
            mayHaveHappened = e.mayHaveHappened
            io.err(failureText(match.name, e, call.json))
            e.code
        } catch (e: IoFailure) {
            recordInputFailure("Command I/O failed")
            io.err("${e.message}\n")
            e.code
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            recordInputFailure("Command execution failed")
            io.err("receptor ${match.name}: internal error: ${e.javaClass.simpleName}: ${e.message}\n")
            Exit.SOFTWARE
        } finally {
            if (mayHaveHappened) call.unaskedNotice?.invoke()
        }
        onResult?.invoke(call, code, failure)
        return code
    }

    private suspend fun printHelp(about: List<String>, caller: Caller, io: Io): Int {
        if (about.isEmpty()) {
            io.out(overview(caller))
            return Exit.OK
        }
        val (command) = match(about) ?: return answerWithoutCommand(about, io)
        io.out(command.help())
        return Exit.OK
    }

    private suspend fun answerWithoutCommand(argv: List<String>, io: Io): Int {
        val groupName = argv.first()
        val inGroup = commands().filter { it.name.split(' ').first() == groupName }
        if (inGroup.isNotEmpty()) {
            val asked = argv.drop(1).firstOrNull()
            if (asked == null || asked == "--help" || asked == "-h") { io.out(groupHelp(groupName, inGroup)); return Exit.OK }
            io.err("receptor: unknown command '$groupName $asked'\n\n" + groupHelp(groupName, inGroup))
            return Exit.USAGE
        }
        io.err("receptor: unknown command '$groupName'. Run 'receptor help'.\n")
        return Exit.USAGE
    }

    var intro: (Caller) -> String = { "" }
    var ownerName: () -> String = { OwnerName.DEFAULT }

    fun overview(caller: Caller? = null): String = buildString {
        append("Use Receptor on this phone.\n\n")
        caller?.let { intro(it) }?.takeIf { it.isNotBlank() }?.let { append(it.trimEnd()).append("\n\n") }
        append("Groups:\n")
        val offered = commands()
        groups.filter { g -> offered.any { it.name.split(' ').first() == g.name } }.forEach { g ->
            append("  ").append(g.name.padEnd(10)).append(g.summary).append('\n')
        }
        val owner = ownerName()
        append("\nIn command lists:\n")
        append("  (asks)  $owner may be asked on the phone, and confirms with a fingerprint.\n")
        append("          A request waits 2 minutes. Put several in one `receptor batch`\n")
        append("          and they are asked once. --why \"…\" adds your reason as a caption.\n")
        append("\nExit codes: 0 ok · 1 failed · 2 usage · 69 unavailable · 75 try later (busy, no answer)\n")
        append("            77 not allowed (see the reason) · 124 timeout · 137 killed\n")
        append("'receptor <group> --help' for commands · --json for JSON Lines\n")
        append("'receptor skill' for a short guide\n")
    }

    private fun groupHelp(name: String, inGroup: List<Command>): String = buildString {
        val g = groups.firstOrNull { it.name == name }
        append("receptor $name").append(g?.let { ": ${it.summary}" } ?: "").append("\n\n")
        inGroup.sortedBy { it.name }.forEach { c ->
            val left = c.name + (if (c.usage.isNotEmpty()) " ${c.usage}" else "")
            append("  ").append(if (left.length < 28) left.padEnd(28) else "$left\n" + " ".repeat(30)).append(c.summary).append(if (c.asks) " (asks)\n" else "\n")
        }
        append("\nAdd --help to any command for its options.\n")
    }

    companion object {
        private val HELP_WORDS = setOf("help", "--help", "-h")

        private fun cap(s: String?) = s?.replaceFirstChar { it.uppercase() }

        fun failureText(command: String, e: CommandFailure, json: Boolean): String {
            if (json && e.reason != null) {
                return ReceptorJson.encodeToString(JsonObject.serializer(), JsonObject(buildMap {
                    put("error", JsonPrimitive(e.reason))
                    put("message", JsonPrimitive(cap(e.message).orEmpty()))
                    e.hint?.let { put("hint", JsonPrimitive(cap(it))) }
                    put("exit", JsonPrimitive(e.code))
                })) + "\n"
            }
            return buildString {
                append("receptor ").append(command).append(": ")
                e.reason?.let { append(it).append(": ") }
                append(if (e.reason != null) cap(e.message) else e.message).append('\n')
                e.hint?.let { append("hint: ").append(cap(it)).append('\n') }
            }
        }
    }
}
