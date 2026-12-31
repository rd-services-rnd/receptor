package app.receptor.broker.upgrade

import android.database.sqlite.SQLiteDatabase
import app.receptor.broker.BrokerLog
import app.receptor.broker.storage.deleteStored
import app.receptor.broker.storage.findStored
import app.receptor.broker.storage.saveStored
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.FailureRecorder
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.prefs.StoredKey.Replaced

internal fun saveSetupPlace(db: SQLiteDatabase) {
    val rows = SetupRows(
        question = db.findStored(Replaced.FIRST_QUESTION),
        signInReturn = db.findStored(Replaced.GATEWAY_SIGN_IN_RETURN),
        isOnComputer = db.findStored(Replaced.CONNECTING_ON_COMPUTER) == ON,
        isSetupDone = db.findStored(Fixed.SETUP_DONE) == ON,
        isSigningIn = db.findStored(Fixed.GATEWAY_SIGN_IN).orEmpty().contains(STARTED_AT),
    )
    rows.toPlace(BrokerLog::recordFailure)?.let { db.saveStored(Fixed.SETUP_PLACE, it) }
    Replaced.entries.forEach(db::deleteStored)
}

internal data class SetupRows(
    val question: String? = null,
    val signInReturn: String? = null,
    val isOnComputer: Boolean = false,
    val isSetupDone: Boolean = false,
    val isSigningIn: Boolean = false,
) {
    fun toPlace(recordInputFailure: FailureRecorder): String? {
        val asked = question?.let { known(it, QUESTIONS, recordInputFailure) }?.let { buildChoice("asked", "question" to it) }
        val app = signInReturn?.takeUnless { it == CHOOSE || it == MANAGE }?.substringBefore(':')?.let { known(it, APPS, recordInputFailure) }
        val choices = when {
            app != null -> listOfNotNull(
                asked, buildChoice("app", "client" to app),
                buildChoice("already_added").takeIf { signInReturn.substringAfter(':') == "true" },
                buildChoice("computer").takeIf { isOnComputer },
            )
            signInReturn == CHOOSE && isSigningIn -> listOfNotNull(asked, buildChoice("sign_in_first"))
            else -> listOfNotNull(asked)
        }
        if (choices.isEmpty()) return null
        return buildJsonObject {
            put("attempt", buildJsonObject { put("choices", JsonArray(choices)) })
            put("isPutOff", isSetupDone && (!isSigningIn || signInReturn == MANAGE))
        }.toString()
    }

    private fun known(value: String, all: Set<String>, recordInputFailure: FailureRecorder): String? =
        value.takeIf { it in all } ?: null.also { recordInputFailure("Unknown set-up choice during upgrade") }

    private fun buildChoice(type: String, vararg fields: Pair<String, String>): JsonObject =
        JsonObject(mapOf("type" to JsonPrimitive(type)) + fields.associate { (name, value) -> name to JsonPrimitive(value) })
}

private const val ON = "1"
private const val STARTED_AT = "\"startedAtMs\""
private const val CHOOSE = "choose"
private const val MANAGE = "manage_address"
private val QUESTIONS = setOf("recent_pets", "recent_steps", "screen_time", "help_me_choose")
private val APPS = setOf("CLAUDE", "CHATGPT", "CLAUDE_CODE", "OTHER")
