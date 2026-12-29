package app.receptor.broker.prompts

import app.receptor.broker.BrokerApp
import app.receptor.broker.commands.BrokerCommands
import app.receptor.broker.abilities.Abilities
import app.receptor.broker.commands.Perms
import app.receptor.broker.commands.PhoneGuide
import app.receptor.broker.commands.Skill
import app.receptor.broker.commands.Status
import app.receptor.broker.health.HealthAccess
import app.receptor.broker.health.dailyHealthMeasures
import app.receptor.broker.health.HealthRecordTypes
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.Clock
import receptor.core.ReceptorJson
import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.abilities.PermsRequest
import receptor.core.apps.UsageEvent
import receptor.core.apps.UsageEventKind
import receptor.core.apps.UsageSummary
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.cli.Call
import receptor.core.cli.Command
import receptor.core.cli.CommandFailure
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.cli.Tier
import receptor.core.cli.health.HealthDayNotes
import receptor.core.expected.ExpectedText
import receptor.core.features.Features
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.shared.ContactSheetLayout.MAX_SHEET_PHOTOS
import receptor.core.shared.FilesList
import receptor.core.shared.FilesRequest
import receptor.core.shared.PhotosGet
import receptor.core.shared.PhotosSearch
import receptor.core.shared.PhotosSheet
import receptor.core.shared.PhotosSubjects
import receptor.core.shared.ReachableFiles
import receptor.core.shared.SharedFiles
import receptor.core.skills.Guide
import receptor.core.wire.ExecMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test

class PretendPhoneTest {
    private val clock = Clock { Instant.parse(NOW).toEpochMilli() }
    private val today = LocalDate.parse(NOW.substringBefore('T'))
    private val registry = BrokerCommands.registry(BrokerApp(), { Features.BASE }) { null }
    private val guides = Guide.general.map { Guide.parse(it, File("src/main/assets", Guide.asset(it)).readBytes()) }

    @Test fun `the pretend phones answer in this app's own words`() = runBlocking {
        val setups = PretendSetup.all.associate { it.name to listAnswers(it) }
        val recorded = buildString {
            appendLine("""{"now":"$NOW","always":[""")
            appendLine(toLines(listHelp()))
            append("],\"setups\":{")
            append(setups.entries.joinToString(",") { (name, answers) -> "\n\"$name\":[\n${toLines(answers)}\n]" })
            appendLine("}}")
        }
        ExpectedText.requireMatch(File(System.getProperty("receptor.pretendPhoneAnswers")), recorded)
    }

    private fun toLines(answers: List<JsonObject>) = answers.joinToString(",\n") { ReceptorJson.encodeToString(JsonObject.serializer(), it) }

    private suspend fun listHelp(): List<JsonObject> {
        val help = PretendAnswers(registry, clock)
        val commands = registry.commands().filterNot { it.name in NEEDS_A_PHONE }
        help.addText("help")
        for (name in commands.flatMap { listOf(it.name.substringBefore(' '), it.name) }.distinct()) {
            help.addRows("help", name.split(' '), fields = arrayOf("text" to JsonPrimitive(help.run("help", *name.split(' ').toTypedArray()).out)))
        }
        for (command in commands) {
            help.addRows(command.name, flags = mapOf("help" to PretendAnswers.GIVEN), fields = arrayOf("text" to JsonPrimitive(command.help())))
        }
        return help.answers
    }

    private suspend fun listAnswers(setup: PretendSetup): List<JsonObject> {
        val photos = PretendPhotos(setup, clock.now())
        val files = ReachableFiles({ SharedFiles() }, { error("Nothing is shared") }, { null })
        val commands = listOf(
            Skill { PhoneGuide(guides, ExecMode.RECEPTOR, Abilities.toUsableLine(setup.facts, setup.on)) },
            Perms({ setup.facts }, { it in setup.on }, { _, id -> id in setup.on }),
            PermsRequest(PretendRequests(setup, clock.now()), { "request" }) { AuditLog(MemoryAuditStore(), clock) },
            buildStatus(setup),
            PhotosSearch(photos, { ZoneOffset.UTC }, { PretendRequests.OWNER }) {}, PhotosGet(photos) {}, PhotosSheet(photos) {}, PhotosSubjects(photos::listKnownSubjects),
            FilesList(files, { ZoneOffset.UTC }) {}, FilesRequest(PretendFileRequests(), { "request" }, { AuditLog(MemoryAuditStore(), clock) }) {},
        )
        val answers = PretendAnswers(CommandRegistry({}, { null }).apply { commands.forEach(::add) }, clock)
        for (topic in guides) answers.addText("skill", listOf(topic.topic))
        for (command in listOf("skill", "perms", "status")) answers.addText(command)
        addRequests(answers)
        if (!setup.sharesPhotos) addNothingShared(answers) else if (AbilityId.FILES in setup.on) addPhotos(answers, setup, photos)
        if (AbilityId.HEALTH in setup.on) addSteps(answers)
        if (AbilityId.USAGE in setup.on) addUsage(answers)
        answers.answers += listRefusals(setup)
        return answers.answers
    }

    private fun buildStatus(setup: PretendSetup) = Status(
        findAgent = { AgentRecord.build(AgentMode.READ_ONLY) }, isAgentPaused = { false }, readLabel = { it }, readHealth = { JsonObject(emptyMap()) },
        readPhone = {
            Status.Phone(false, PretendRequests.OWNER, Features.BASE, emptyMap(), false, null, null, emptyList(),
                Abilities.toAgentLine(setup.facts, setup.on), setup.photoSearch.toStatusLine())
        },
    )

    private suspend fun addRequests(answers: PretendAnswers) {
        answers.addText("perms request", given = AbilityId.entries.take(1).map { it.key }, flags = mapOf("why" to PretendAnswers.LEFT_OUT))
        for (ability in AbilityId.entries) {
            val output = answers.run("perms", "request", ability.key, "--why", "x", "--json")
            if (output.out.isEmpty()) answers.addText("perms request", listOf(ability.key), listOf("--why", "x"))
            else answers.addRows("perms request", listOf(ability.key), fields = arrayOf("rows" to JsonArray(listOf(PretendAnswers.readRow(output)))))
        }
    }

    private suspend fun addNothingShared(answers: PretendAnswers) {
        for (words in listOf(listOf("subject", "Cat"), listOf("text", "x"), listOf("since", "7d"), listOf("sheet", PATH))) {
            answers.addText("photos search", given = listOf("--${words.first()}", words.last()), flags = mapOf(words.first() to PretendAnswers.GIVEN))
        }
        for (command in listOf("photos search", "files list")) answers.addText(command)
        answers.addRows("files request", fields = arrayOf("rows" to JsonArray(listOf(PretendAnswers.readRow(answers.run("files", "request", "photos", "--json"))))))
    }

    private suspend fun addPhotos(answers: PretendAnswers, setup: PretendSetup, photos: PretendPhotos) {
        answers.addText("photos subjects")
        val subject = mapOf("subject" to PretendAnswers.GIVEN)
        val isSubjectOn = setup.photoSearch.settings.isSubjectOn
        if (!isSubjectOn) answers.addText("photos search", given = listOf("--subject", "Cat"), flags = subject)
        answers.addText("photos search", given = listOf("--text", "x"), flags = mapOf("text" to PretendAnswers.GIVEN))
        for (subjectWords in listOfNotNull(listOf("--subject", "Cat").takeIf { isSubjectOn }, emptyList())) for (hasSheet in listOf(true, false)) {
            val sheetWords = if (hasSheet) listOf("--sheet", PATH) else emptyList()
            val words = listOf("photos", "search") + subjectWords + sheetWords
            val found = answers.run(*(words + listOf("--limit", "$DEFAULT_PHOTOS", "--json")).toTypedArray())
            photos.hasPhotos = false
            val empty = answers.run(*words.toTypedArray())
            photos.hasPhotos = true
            val emptyNotes = PretendAnswers.listNotes(empty.err)
            val foundNotes = PretendAnswers.listNotes(found.err)
            val flags = (if (subjectWords.isEmpty()) emptyMap() else subject) + (if (hasSheet) mapOf("sheet" to PretendAnswers.GIVEN) else emptyMap())
            answers.addRows("photos search", flags = flags, fields = arrayOf(
                "rows" to JsonPrimitive("photos"), "limit" to JsonPrimitive(DEFAULT_PHOTOS), "row" to toPhotoRow(PretendAnswers.readRow(found)),
                "text" to JsonPrimitive(empty.out),
                "notes" to JsonArray((emptyNotes - foundNotes.toSet()).map { PretendAnswers.buildNote(it, "none") } + foundNotes.map { toPhotoNote(it, isAlways = it in emptyNotes) }),
            ))
        }
        for ((command, args) in listOf("photos sheet" to listOf("a", "b"), "photos get" to listOf(PretendPhotos.ID))) {
            val row = PretendAnswers.readRow(answers.run(*command.split(' ').toTypedArray(), *args.toTypedArray(), "--json"))
            answers.addRows(command, fields = arrayOf("rows" to JsonPrimitive("picture"), "row" to toPhotoRow(row)))
        }
    }

    private fun toPhotoRow(row: JsonObject): JsonElement =
        JsonObject(row.mapValues { (key, value) -> if (key in setOf("time", "number", "photos")) JsonPrimitive("{$key}") else value })

    private fun toPhotoNote(note: String, isAlways: Boolean): JsonElement = when {
        note.startsWith("Note: there are more.") -> PretendAnswers.buildNote(note.replace("than $DEFAULT_PHOTOS", "than {limit}"), "more")
        note.endsWith("the first $MAX_SHEET_PHOTOS photos.") -> PretendAnswers.buildNote(note, "past_sheet")
        else -> PretendAnswers.buildNote(note.replace("${PretendSetup.SEARCHED_PHOTOS} of ${PretendSetup.TOTAL_PHOTOS}", "{searched} of {total}"), if (isAlways) null else "some")
    }

    private suspend fun addSteps(answers: PretendAnswers) {
        val access = HealthAccess.of(setup(AbilityId.HEALTH).chosen, setup(AbilityId.HEALTH).held)
        val refused = PretendAnswers(CommandRegistry({}, { null }).apply { add(DailyGate(access)) }, clock)
        for (type in dailyHealthMeasures.keys - STEPS) refused.addText("health daily", listOf(type))
        answers.answers += refused.answers
        val days = (0L..4L).map { today.minusDays(it) }
        fun toNote(hasData: Map<LocalDate, Boolean>) = HealthDayNotes.list(hasData, today).single()
        answers.addRows("health daily", listOf(STEPS), fields = arrayOf(
            "rows" to JsonPrimitive(STEPS), "since" to JsonPrimitive("6d"),
            "row" to ReceptorJson.parseToJsonElement("""{"date":"{date}","value":"{value}","unit":"${dailyHealthMeasures.getValue(STEPS).unit}","sources":"{sources}"}"""),
            "text" to JsonPrimitive("(no $STEPS between {since} and {until})"),
            "notes" to JsonArray(listOf(
                PretendAnswers.buildNote(toNote(days.associateWith { true }), "today"),
                PretendAnswers.buildNote(toNote(days.drop(1).associateWith { it != days.last() }), "unknown_days"),
                PretendAnswers.buildNote(toNote(mapOf(days[1] to true)), "few_days"),
                PretendAnswers.buildNote(toNote(emptyMap()), "none"),
            )),
        ))
    }

    private fun setup(ability: AbilityId) = PretendSetup("", setOf(ability)).facts.health

    private suspend fun addUsage(answers: PretendAnswers) {
        answers.addRows("usage stats", fields = arrayOf("rows" to JsonPrimitive("app_minutes"), "since" to JsonPrimitive("0d"), "text" to JsonPrimitive(Call.EMPTY_LIST)))
        val first = today.minusDays(2)
        val used = listOf(UsageEventKind.SCREEN_ON, UsageEventKind.UNLOCKED).map { UsageEvent(first.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(), it) }
        suspend fun read(since: LocalDate, events: List<UsageEvent>) =
            PretendAnswers(CommandRegistry({}, { null }).apply { add(UsageSummary({ PretendUsage(events) }) { ZoneOffset.UTC }) }, clock).run("usage", "summary", "--since", "$since")
        fun toNote(output: PretendAnswers.Output) = PretendAnswers.listNotes(output.err).single().replace("$first", "{first}")
        answers.addRows("usage summary", fields = arrayOf(
            "rows" to JsonPrimitive("usage_days"), "since" to JsonPrimitive("6d"), "text" to JsonPrimitive(read(first, emptyList()).out.replace("$first", "{since}")),
            "notes" to JsonArray(listOf(
                PretendAnswers.buildNote(toNote(read(first.minusDays(2), used)), "late_start"),
                PretendAnswers.buildNote(toNote(read(first, used)), "whole_record"),
            )),
        ))
    }

    private suspend fun listRefusals(setup: PretendSetup): List<JsonObject> {
        val gate = object : Gate {
            override fun findEarlyRefusal(call: Call): CommandFailure =
                Abilities.check(call, Features.BASE, { AbilityChoice.build(it in setup.on, it in setup.on) }) {} ?: Reasons.fail(Reason.UNAVAILABLE, "Not recorded.")
            override suspend fun admit(call: Call): CommandFailure? = null
        }
        val refusals = PretendAnswers(CommandRegistry({}, gate).apply { registry.commands().forEach(::add) }, clock)
        for (command in registry.commands()) refusals.addRefusal(command.name)
        for (command in listOf("files list", "files read")) refusals.addRefusal(command, listOf("shared"))
        return refusals.answers
    }

    private class DailyGate(private val access: HealthAccess) : Command() {
        override val name = "health daily"
        override val summary = ""
        override val tier = Tier.READ
        override suspend fun run(call: Call): Int {
            val type = call.args.positionals.single()
            access.requireRead(type, HealthRecordTypes.all.getValue(type))
            error("$type isn't refused")
        }
    }

    private companion object {
        const val NOW = "2026-06-18T19:30:00Z"
        const val PATH = "{path}"
        const val STEPS = "steps"
        const val DEFAULT_PHOTOS = 50
        val NEEDS_A_PHONE = setOf("update check", "update install")
    }
}
