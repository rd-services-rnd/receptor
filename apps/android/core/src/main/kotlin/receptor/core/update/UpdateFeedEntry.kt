package receptor.core.update

import receptor.core.findWholeNumber
import receptor.core.findText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.cli.StdinLimit
import receptor.core.sandbox.SandboxSlot
import java.time.LocalDate
import java.time.format.DateTimeParseException

data class UpdateFeedEntry(
    val version: String,
    val build: Long,
    val commit: String,
    val date: LocalDate,
    val notes: List<String>,
    val sizeBytes: Long,
    val sha256: String,
    val runtime: ApkDigest,
    val sandboxes: Map<SandboxSlot, ApkDigest> = emptyMap(),
) {
    val label: String get() = "$version ($build)"

    fun toJson(): JsonObject = buildJsonObject {
        put(VERSION, version)
        put(BUILD, build)
        put(COMMIT, commit)
        put(DATE, date.toString())
        put(NOTES, buildJsonArray { notes.forEach { add(JsonPrimitive(it)) } })
        put(SIZE, sizeBytes)
        put(SHA256, sha256)
        put(RUNTIME, buildDigestJson(runtime))
        put(SANDBOXES, buildJsonObject {
            sandboxes.forEach { (slot, apk) ->
                put(slot.key, buildDigestJson(apk))
            }
        })
    }

    private fun buildDigestJson(apk: ApkDigest): JsonObject = buildJsonObject {
        put(SIZE, apk.sizeBytes)
        put(SHA256, apk.sha256)
    }

    data class ApkDigest(val sizeBytes: Long, val sha256: String)

    companion object {
        const val VERSION = "version"
        const val BUILD = "build"
        const val COMMIT = "commit"
        const val DATE = "date"
        const val NOTES = "notes"
        const val SIZE = "size"
        const val SHA256 = "sha256"
        const val RUNTIME = "runtime"
        const val SANDBOXES = "sandboxes"
        val APK_FIELDS = setOf(SIZE, SHA256)
        val FIELDS = setOf(VERSION, BUILD, COMMIT, DATE, NOTES, SIZE, SHA256, RUNTIME, SANDBOXES)

        const val MAX_BUILD = 2_100_000_000L
        val BUILDS = 1..MAX_BUILD
        val MAX_APK_BYTES = StdinLimit.UPDATE_APK.maxBytes
        const val MAX_NOTES = 5
        const val MAX_NOTE_CHARS = 200
        private val VERSION_SHAPE = Regex("^\\d{1,4}\\.\\d{1,4}\\.\\d{1,10}$")
        private val COMMIT_SHAPE = Regex("^[0-9a-f]{40}$")
        private val SHA256_SHAPE = Regex("^[0-9a-f]{64}$")
        private val DATE_SHAPE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

        fun parse(fields: JsonObject): UpdateFeedEntry {
            require(fields.keys == FIELDS) { "update feed fields are not the protocol's" }
            val apk = parseDigest(fields)
            return UpdateFeedEntry(
                version = fields.requireText(VERSION).also { require(VERSION_SHAPE.matches(it)) { "update feed version is malformed" } },
                build = fields.requireWhole(BUILD).also { require(it in BUILDS) { "update feed build is out of range" } },
                commit = fields.requireText(COMMIT).also { require(COMMIT_SHAPE.matches(it)) { "update feed commit is malformed" } },
                date = parseDate(fields.requireText(DATE)),
                notes = parseNotes(fields[NOTES]),
                sizeBytes = apk.sizeBytes,
                sha256 = apk.sha256,
                runtime = parseExactDigest(fields[RUNTIME], "runtime feed entry"),
                sandboxes = parseSandboxes(fields[SANDBOXES]),
            )
        }

        private fun parseSandboxes(value: Any?): Map<SandboxSlot, ApkDigest> {
            val fields = requireNotNull(value as? JsonObject) { "sandbox feed entries are not an object" }
            return fields.map { (key, value) ->
                val slot = requireNotNull(SandboxSlot.findByKey(key)) { "sandbox feed slot is unknown" }
                slot to parseExactDigest(value, "sandbox feed entry")
            }.toMap()
        }

        private fun parseExactDigest(value: Any?, label: String): ApkDigest {
            val apk = requireNotNull(value as? JsonObject) { "$label is not an object" }
            require(apk.keys == APK_FIELDS) { "$label fields are not the protocol's" }
            return parseDigest(apk)
        }

        private fun parseDigest(fields: JsonObject) = ApkDigest(
            sizeBytes = fields.requireWhole(SIZE).also { require(it in 1..MAX_APK_BYTES) { "update feed size is out of range" } },
            sha256 = fields.requireText(SHA256).also { require(SHA256_SHAPE.matches(it)) { "update feed sha256 is malformed" } },
        )

        private fun parseDate(text: String): LocalDate {
            require(DATE_SHAPE.matches(text)) { "update feed date is malformed" }
            return try { LocalDate.parse(text) } catch (e: DateTimeParseException) { throw IllegalArgumentException("update feed date is malformed", e) }
        }

        private fun parseNotes(value: Any?): List<String> {
            val notes = requireNotNull(value as? JsonArray) { "update feed notes are not a list" }
            require(notes.size <= MAX_NOTES) { "update feed has too many notes" }
            return notes.map { note ->
                val text = requireNotNull((note as? JsonPrimitive)?.takeIf { it.isString }?.content) { "update feed note is not text" }
                require(text.isNotBlank() && text.length <= MAX_NOTE_CHARS) { "update feed note is empty or too long" }
                text
            }
        }

        private fun JsonObject.requireText(key: String): String = requireNotNull(findText(key)) { "update feed $key is not text" }

        private fun JsonObject.requireWhole(key: String): Long = requireNotNull(findWholeNumber(key)) { "update feed $key is not a whole number" }
    }
}
